package main

import (
	"encoding/binary"
	"net"
	"testing"
	"time"
)

func TestDiscoveryUDP(t *testing.T) {
	packet := make([]byte, 20+8+4)
	packet[0] = 0x45
	binary.BigEndian.PutUint16(packet[2:4], uint16(len(packet)))
	packet[9] = 17
	copy(packet[12:16], net.IPv4(192, 168, 90, 180).To4())
	copy(packet[16:20], net.IPv4(255, 255, 255, 255).To4())
	binary.BigEndian.PutUint16(packet[20:22], 42000)
	binary.BigEndian.PutUint16(packet[22:24], 1716)
	binary.BigEndian.PutUint16(packet[24:26], 12)
	copy(packet[28:], []byte("test"))

	udp, destination, ok := discoveryUDP(packet)
	if !ok || binary.BigEndian.Uint16(udp[2:4]) != 1716 || !destination.Equal(net.IPv4bcast) {
		t.Fatalf("unexpected parsed packet: ok=%v destination=%v", ok, destination)
	}
	packet[9] = 6
	if _, _, ok := discoveryUDP(packet); ok {
		t.Fatal("accepted a non-UDP packet")
	}
}

func TestAllowedDiscoveryPort(t *testing.T) {
	for _, port := range []uint16{1716, 1900, 3702, 5353, 5355} {
		if !allowedDiscoveryPort(port) {
			t.Errorf("discovery port %d was not allowed", port)
		}
	}
	if allowedDiscoveryPort(67) || allowedDiscoveryPort(68) || allowedDiscoveryPort(8080) {
		t.Fatal("relay must not forward DHCP or arbitrary UDP ports")
	}
}

func TestDeduplicatorDropsShortLoopDuplicates(t *testing.T) {
	deduplicator := &deduplicator{seen: make(map[[32]byte]time.Time)}
	packet := []byte("discovery datagram")
	if deduplicator.isDuplicate(packet) {
		t.Fatal("first discovery packet was marked duplicate")
	}
	if !deduplicator.isDuplicate(packet) {
		t.Fatal("repeated discovery packet was not suppressed")
	}
	if deduplicator.isDuplicate([]byte("different discovery datagram")) {
		t.Fatal("different discovery packet was marked duplicate")
	}
}

func TestUDPChecksumAfterDestinationRewrite(t *testing.T) {
	source := net.IPv4(192, 168, 90, 180).To4()
	destination := net.IPv4(255, 255, 255, 255).To4()
	udp := make([]byte, 12)
	binary.BigEndian.PutUint16(udp[0:2], 42000)
	binary.BigEndian.PutUint16(udp[2:4], 1716)
	binary.BigEndian.PutUint16(udp[4:6], uint16(len(udp)))
	copy(udp[8:], []byte("test"))
	binary.BigEndian.PutUint16(udp[6:8], udpChecksum(source, destination, udp))

	segment := make([]byte, 12+len(udp))
	copy(segment[0:4], source)
	copy(segment[4:8], destination)
	segment[9] = 17
	binary.BigEndian.PutUint16(segment[10:12], uint16(len(udp)))
	copy(segment[12:], udp)
	if checksum(segment) != 0 {
		t.Fatal("computed UDP checksum did not validate")
	}
}
