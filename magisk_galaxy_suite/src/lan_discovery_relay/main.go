package main

import (
	"crypto/sha256"
	"encoding/binary"
	"log"
	"math/bits"
	"net"
	"os"
	"sync"
	"syscall"
	"time"
)

const (
	eThernetProtocolIPv4 = 0x0800
	packetOutgoing       = 4
	packetBroadcast      = 1
	packetMulticast      = 2
)

type relay struct {
	from *net.Interface
	to   *net.Interface
	rxfd int
	txfd int
	seen *deduplicator
}

type deduplicator struct {
	mu   sync.Mutex
	seen map[[sha256.Size]byte]time.Time
}

func main() {
	if len(os.Args) != 4 || os.Args[3] != "--source-preserving-v2" {
		log.Fatalf("usage: %s <lan-interface> <hotspot-interface> --source-preserving-v2", os.Args[0])
	}
	lan, err := net.InterfaceByName(os.Args[1])
	if err != nil {
		log.Fatal(err)
	}
	hotspot, err := net.InterfaceByName(os.Args[2])
	if err != nil {
		log.Fatal(err)
	}
	if lan.Index == hotspot.Index {
		log.Fatal("interfaces must be different")
	}

	forwarders := make([]*relay, 0, 2)
	seen := &deduplicator{seen: make(map[[sha256.Size]byte]time.Time)}
	for _, pair := range [][2]*net.Interface{{lan, hotspot}, {hotspot, lan}} {
		rxfd, err := openPacketSocket(pair[0])
		if err != nil {
			log.Fatal(err)
		}
		txfd, err := openPacketSocket(nil)
		if err != nil {
			syscall.Close(rxfd)
			log.Fatal(err)
		}
		forwarders = append(forwarders, &relay{from: pair[0], to: pair[1], rxfd: rxfd, txfd: txfd, seen: seen})
	}
	log.Printf("preserving IPv4 discovery relay active: %s <-> %s", lan.Name, hotspot.Name)

	var group sync.WaitGroup
	for _, forwarder := range forwarders {
		group.Add(1)
		go func(r *relay) {
			defer group.Done()
			r.forward()
		}(forwarder)
	}
	group.Wait()
}

func openPacketSocket(iface *net.Interface) (int, error) {
	protocol := int(hostToNetwork16(eThernetProtocolIPv4))
	fd, err := syscall.Socket(syscall.AF_PACKET, syscall.SOCK_DGRAM, protocol)
	if err != nil {
		return -1, err
	}
	if iface != nil {
		address := &syscall.SockaddrLinklayer{Ifindex: iface.Index, Protocol: uint16(protocol)}
		if err := syscall.Bind(fd, address); err != nil {
			syscall.Close(fd)
			return -1, err
		}
	}
	return fd, nil
}

func (r *relay) forward() {
	packet := make([]byte, 65535)
	address := &syscall.SockaddrLinklayer{
		Ifindex:  r.to.Index,
		Protocol: hostToNetwork16(eThernetProtocolIPv4),
		Halen:    6,
	}
	for {
		n, source, err := syscall.Recvfrom(r.rxfd, packet, 0)
		if err != nil {
			log.Printf("receive on %s failed: %v", r.from.Name, err)
			continue
		}
		linkAddress, ok := source.(*syscall.SockaddrLinklayer)
		if !ok || linkAddress.Pkttype == packetOutgoing {
			continue
		}
		payload := packet[:n]
		udp, destination, ok := discoveryUDP(payload)
		if !ok || !allowedDiscoveryPort(binary.BigEndian.Uint16(udp[2:4])) {
			continue
		}
		if r.seen.isDuplicate(payload) {
			continue
		}
		if linkAddress.Pkttype != packetBroadcast && linkAddress.Pkttype != packetMulticast && !destination.IsMulticast() && !destination.Equal(net.IPv4bcast) {
			continue
		}
		if isDirectedBroadcast(destination, r.from) {
			destination = net.IPv4bcast
			copy(payload[16:20], destination.To4())
			payload[10], payload[11] = 0, 0
			binary.BigEndian.PutUint16(payload[10:12], checksum(payload[:int(payload[0]&0x0f)*4]))
			if binary.BigEndian.Uint16(udp[6:8]) != 0 {
				udp[6], udp[7] = 0, 0
				udpLength := int(binary.BigEndian.Uint16(udp[4:6]))
				binary.BigEndian.PutUint16(udp[6:8], udpChecksum(payload[12:16], payload[16:20], udp[:udpLength]))
			}
		}
		setDestinationMAC(&address.Addr, destination)
		if err := syscall.Sendto(r.txfd, payload, 0, address); err != nil {
			log.Printf("send %s -> %s failed: %v", r.from.Name, r.to.Name, err)
			continue
		}
		if binary.BigEndian.Uint16(udp[2:4]) == 1716 {
			log.Printf("forwarded KDE Connect discovery %s -> %s from %s:%d to %s:1716",
				r.from.Name, r.to.Name, net.IP(payload[12:16]), binary.BigEndian.Uint16(udp[0:2]), destination)
		}
	}
}

func (d *deduplicator) isDuplicate(packet []byte) bool {
	key := sha256.Sum256(packet)
	now := time.Now()
	d.mu.Lock()
	defer d.mu.Unlock()
	if previous, exists := d.seen[key]; exists && now.Sub(previous) < 300*time.Millisecond {
		return true
	}
	d.seen[key] = now
	if len(d.seen) > 2048 {
		for candidate, timestamp := range d.seen {
			if now.Sub(timestamp) >= 300*time.Millisecond {
				delete(d.seen, candidate)
			}
		}
	}
	return false
}

func discoveryUDP(packet []byte) ([]byte, net.IP, bool) {
	if len(packet) < 28 || packet[0]>>4 != 4 || packet[9] != syscall.IPPROTO_UDP {
		return nil, nil, false
	}
	headerLength := int(packet[0]&0x0f) * 4
	totalLength := int(binary.BigEndian.Uint16(packet[2:4]))
	if headerLength < 20 || totalLength < headerLength+8 || totalLength > len(packet) {
		return nil, nil, false
	}
	fragment := binary.BigEndian.Uint16(packet[6:8])
	if fragment&0x3fff != 0 {
		return nil, nil, false
	}
	udp := packet[headerLength:totalLength]
	udpLength := int(binary.BigEndian.Uint16(udp[4:6]))
	if udpLength < 8 || udpLength > len(udp) {
		return nil, nil, false
	}
	destination := net.IPv4(packet[16], packet[17], packet[18], packet[19])
	return udp, destination, true
}

func allowedDiscoveryPort(port uint16) bool {
	switch port {
	case 1716, 1900, 3702, 5353, 5355:
		return true
	default:
		return false
	}
}

func isDirectedBroadcast(destination net.IP, iface *net.Interface) bool {
	for _, address := range interfaceIPv4Networks(iface) {
		ip := address.IP.To4()
		mask := net.IP(address.Mask).To4()
		if ip == nil || mask == nil {
			continue
		}
		broadcast := net.IPv4(ip[0]|^mask[0], ip[1]|^mask[1], ip[2]|^mask[2], ip[3]|^mask[3])
		if destination.Equal(broadcast) {
			return true
		}
	}
	return false
}

func interfaceIPv4Networks(iface *net.Interface) []*net.IPNet {
	addresses, err := iface.Addrs()
	if err != nil {
		return nil
	}
	var networks []*net.IPNet
	for _, address := range addresses {
		_, network, err := net.ParseCIDR(address.String())
		if err == nil && network.IP.To4() != nil {
			networks = append(networks, network)
		}
	}
	return networks
}

func setDestinationMAC(address *[8]uint8, destination net.IP) {
	if destination.Equal(net.IPv4bcast) {
		copy(address[:6], []byte{0xff, 0xff, 0xff, 0xff, 0xff, 0xff})
		return
	}
	ip := destination.To4()
	if ip != nil && ip[0] >= 224 && ip[0] <= 239 {
		copy(address[:6], []byte{0x01, 0x00, 0x5e, ip[1] & 0x7f, ip[2], ip[3]})
		return
	}
	copy(address[:6], []byte{0xff, 0xff, 0xff, 0xff, 0xff, 0xff})
}

func udpChecksum(source, destination, udp []byte) uint16 {
	segmentLength := len(udp)
	data := make([]byte, 12+segmentLength)
	copy(data[0:4], source)
	copy(data[4:8], destination)
	data[9] = syscall.IPPROTO_UDP
	binary.BigEndian.PutUint16(data[10:12], uint16(segmentLength))
	copy(data[12:], udp)
	result := checksum(data)
	if result == 0 {
		return 0xffff
	}
	return result
}

func checksum(data []byte) uint16 {
	var sum uint32
	for len(data) >= 2 {
		sum += uint32(binary.BigEndian.Uint16(data[:2]))
		data = data[2:]
	}
	if len(data) == 1 {
		sum += uint32(data[0]) << 8
	}
	for sum>>16 != 0 {
		sum = (sum & 0xffff) + (sum >> 16)
	}
	return ^uint16(sum)
}

func hostToNetwork16(value uint16) uint16 {
	return bits.ReverseBytes16(value)
}

func init() {
	log.SetFlags(log.LstdFlags | log.Lmicroseconds)
}
