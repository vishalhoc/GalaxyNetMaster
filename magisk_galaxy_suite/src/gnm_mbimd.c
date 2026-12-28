/*
 * gnm_mbimd.c -- Minimal static MBIM 1.0 Basic Connect responder daemon
 * for /dev/mbim_ctrl (GalaxyNetMaster f_mbim.c gadget driver).
 *
 * Usage: gnm_mbimd <client_ip> <gw_ip> <dns1> [dns2] [operator]
 * Example: gnm_mbimd 10.188.0.2 10.188.0.1 117.96.122.208 117.96.122.80 "Airtel 5G"
 */

#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define MBIM_DEV "/dev/mbim_ctrl"
#define MBIM_MAX_MSG 4096

/* MBIM Message Types */
#define MBIM_OPEN_MSG             0x00000001U
#define MBIM_CLOSE_MSG            0x00000002U
#define MBIM_COMMAND_MSG          0x00000003U
#define MBIM_HOST_ERROR_MSG       0x00000004U
#define MBIM_OPEN_DONE            0x80000001U
#define MBIM_CLOSE_DONE           0x80000002U
#define MBIM_COMMAND_DONE         0x80000003U
#define MBIM_FUNCTION_ERROR_MSG   0x80000004U

/* MBIM Status Codes */
#define MBIM_STATUS_SUCCESS           0U
#define MBIM_STATUS_NO_DEVICE_SUPPORT 2U
#define MBIM_STATUS_FAILURE           3U

/* MBIM Basic Connect CIDs */
#define CID_DEVICE_CAPS            1U
#define CID_SUBSCRIBER_READY       2U
#define CID_RADIO_STATE            3U
#define CID_PIN                    4U
#define CID_PIN_LIST               5U
#define CID_HOME_PROVIDER          6U
#define CID_PREFERRED_PROVIDERS    7U
#define CID_VISIBLE_PROVIDERS      8U
#define CID_REGISTER_STATE         9U
#define CID_PACKET_SERVICE         10U
#define CID_SIGNAL_STATE           11U
#define CID_CONNECT                12U
#define CID_PROVISIONED_CONTEXTS   13U
#define CID_IP_CONFIGURATION       15U
#define CID_DEVICE_SERVICES        16U
#define CID_NETWORK_IDLE_HINT      19U

/* a289cc33-bcbb-8b4f-b6b0-133ec2aae6df */
static const uint8_t UUID_BASIC_CONNECT[16] = {
	0xa2, 0x89, 0xcc, 0x33, 0xbc, 0xbb, 0x8b, 0x4f,
	0xb6, 0xb0, 0x13, 0x3e, 0xc2, 0xaa, 0xe6, 0xdf
};

/* 7e5e2a7e-4e6f-7272-736b-656e7e5e2a7e (MBIMContextTypeInternet) */
static const uint8_t UUID_CONTEXT_INTERNET[16] = {
	0x7e, 0x5e, 0x2a, 0x7e, 0x4e, 0x6f, 0x72, 0x72,
	0x73, 0x6b, 0x65, 0x6e, 0x7e, 0x5e, 0x2a, 0x7e
};

static volatile sig_atomic_t g_stop = 0;
static uint32_t g_client_ip = 0; /* network byte order */
static uint32_t g_gw_ip = 0;
static uint32_t g_dns1 = 0;
static uint32_t g_dns2 = 0;
static const char *g_operator = "5G NR";
static uint32_t g_radio_sw = 1;
static uint32_t g_connected = 0;

static void on_sig(int s) { (void)s; g_stop = 1; }

static void put32(uint8_t *p, uint32_t v) {
	p[0] = v & 0xff; p[1] = (v >> 8) & 0xff;
	p[2] = (v >> 16) & 0xff; p[3] = (v >> 24) & 0xff;
}

static uint32_t get32(const uint8_t *p) {
	return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
	       ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static uint32_t align4(uint32_t x) { return (x + 3U) & ~3U; }

/* Write ASCII string as UTF-16LE into info buffer data region; returns byte len */
static uint32_t put_utf16(uint8_t *dst, const char *s) {
	uint32_t n = 0;
	while (*s) {
		dst[n++] = (uint8_t)(*s++);
		dst[n++] = 0;
	}
	return n;
}

static void write_pair(uint8_t *info, uint32_t pair_off, uint32_t *cursor, const char *s) {
	uint32_t start = align4(*cursor);
	uint32_t len = put_utf16(info + start, s);
	put32(info + pair_off, start);
	put32(info + pair_off + 4, len);
	*cursor = align4(start + len);
}

static void send_msg(int fd, const uint8_t *buf, uint32_t len) {
	ssize_t w = write(fd, buf, len);
	if (w < 0)
		fprintf(stderr, "gnm_mbimd: write(%u) failed: %s\n", len, strerror(errno));
}

static void send_open_done(int fd, uint32_t tid, uint32_t status) {
	uint8_t rsp[16];
	memset(rsp, 0, sizeof(rsp));
	put32(rsp + 0, MBIM_OPEN_DONE);
	put32(rsp + 4, 16);
	put32(rsp + 8, tid);
	put32(rsp + 12, status);
	send_msg(fd, rsp, 16);
}

static void send_close_done(int fd, uint32_t tid) {
	uint8_t rsp[16];
	memset(rsp, 0, sizeof(rsp));
	put32(rsp + 0, MBIM_CLOSE_DONE);
	put32(rsp + 4, 16);
	put32(rsp + 8, tid);
	put32(rsp + 12, MBIM_STATUS_SUCCESS);
	send_msg(fd, rsp, 16);
}

static void send_cmd_done(int fd, uint32_t tid, const uint8_t *uuid, uint32_t cid,
                          uint32_t status, const uint8_t *info, uint32_t info_len) {
	uint8_t rsp[MBIM_MAX_MSG];
	uint32_t total = 48 + info_len;
	if (total > sizeof(rsp)) total = sizeof(rsp), info_len = sizeof(rsp) - 48;
	memset(rsp, 0, total);
	put32(rsp + 0, MBIM_COMMAND_DONE);
	put32(rsp + 4, total);
	put32(rsp + 8, tid);
	put32(rsp + 12, 1); /* TotalFragments */
	put32(rsp + 16, 0); /* CurrentFragment */
	memcpy(rsp + 20, uuid, 16);
	put32(rsp + 36, cid);
	put32(rsp + 40, status);
	put32(rsp + 44, info_len);
	if (info_len > 0 && info)
		memcpy(rsp + 48, info, info_len);
	send_msg(fd, rsp, total);
}

static void handle_basic_connect(int fd, uint32_t tid, uint32_t cid,
                                 uint32_t cmd_type, const uint8_t *in, uint32_t in_len) {
	uint8_t info[1024];
	memset(info, 0, sizeof(info));

	switch (cid) {
	case CID_DEVICE_CAPS: {
		uint32_t cur = 64;
		put32(info + 0, 1);          /* DeviceType: Embedded */
		put32(info + 4, 1);          /* CellularClass: GSM */
		put32(info + 8, 1);          /* VoiceClass: NoVoice */
		put32(info + 12, 1);         /* SimClass: Removable */
		put32(info + 16, 0x20U | 0x80000000U); /* DataClass: LTE | Custom */
		put32(info + 20, 0);         /* SmsCaps */
		put32(info + 24, 0);         /* ControlCaps */
		put32(info + 28, 1);         /* MaxSessions */
		write_pair(info, 32, &cur, "5G NR");
		write_pair(info, 40, &cur, "350000000000001");
		write_pair(info, 48, &cur, "GNM-MBIM-1.0");
		write_pair(info, 56, &cur, "SM-M326B");
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_SUBSCRIBER_READY: {
		uint32_t cur = 28;
		put32(info + 0, 1); /* ReadyState: Initialized */
		write_pair(info, 4, &cur, "405000000000001"); /* SubscriberId */
		write_pair(info, 12, &cur, "89910000000000000001"); /* SimIccId */
		put32(info + 20, 0); /* ReadyInfo */
		put32(info + 24, 0); /* ElementCount */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_RADIO_STATE: {
		if (cmd_type == 1 && in_len >= 4)
			g_radio_sw = get32(in) ? 1U : 0U;
		put32(info + 0, 1);          /* HwRadioState: On */
		put32(info + 4, g_radio_sw); /* SwRadioState */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case CID_PIN: {
		put32(info + 0, 0); /* PinType: None */
		put32(info + 4, 0); /* PinState: Unlocked */
		put32(info + 8, 3); /* RemainingAttempts */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 12);
		break;
	}
	case CID_PIN_LIST: {
		/* MBIM_PIN_LIST_INFO: 12 x MBIM_PIN_DESC (each 16 bytes: PinMode, PinFormat, PinLengthMin, PinLengthMax) = 192 bytes */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 192);
		break;
	}
	case CID_HOME_PROVIDER: {
		/* MBIM_PROVIDER: ProviderId(8) ProviderState(4) ProviderName(8) CellularClass(4) Rssi(4) ErrorRate(4) = 32 bytes */
		uint32_t cur = 32;
		write_pair(info, 0, &cur, "40445");
		put32(info + 8, 1); /* MBIM_PROVIDER_STATE_HOME */
		write_pair(info, 12, &cur, g_operator);
		put32(info + 20, 1); /* GSM */
		put32(info + 24, 28);
		put32(info + 28, 99);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_PREFERRED_PROVIDERS:
	case CID_VISIBLE_PROVIDERS: {
		/* ElementCount = 0 */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_PROVISIONED_CONTEXTS: {
		/* MBIM_PROVISIONED_CONTEXTS_INFO: ElementCount(4) + OL_PAIR_LIST(8) + MBIM_CONTEXT element */
		uint32_t elem_off = 12;
		uint32_t cur = 64; /* 52 bytes fixed inside MBIM_CONTEXT: Id(4) Type(16) Access(8) User(8) Pass(8) Comp(4) Auth(4) */
		uint32_t c_off = elem_off;
		put32(info + 0, 1); /* ElementCount */
		put32(info + 4, c_off);
		put32(info + c_off + 0, 1); /* ContextId = 1 */
		memcpy(info + c_off + 4, UUID_CONTEXT_INTERNET, 16);
		/* AccessString, UserName, Password offsets are relative to MBIM_CONTEXT start! */
		uint32_t rel = 52;
		uint32_t n;
		n = put_utf16(info + c_off + rel, "internet");
		put32(info + c_off + 20, rel);
		put32(info + c_off + 24, n);
		rel = align4(rel + n);
		put32(info + c_off + 28, 0); put32(info + c_off + 32, 0);
		put32(info + c_off + 36, 0); put32(info + c_off + 40, 0);
		put32(info + c_off + 44, 0); /* Compression: None */
		put32(info + c_off + 48, 0); /* AuthProtocol: None */
		put32(info + 8, rel); /* Length */
		cur = c_off + rel;
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_NETWORK_IDLE_HINT: {
		uint32_t st = (in_len >= 4) ? get32(in) : 0;
		put32(info + 0, st);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_REGISTER_STATE: {
		uint32_t cur = 48;
		put32(info + 0, 0);          /* NwError */
		put32(info + 4, 3);          /* RegisterState: Home */
		put32(info + 8, 1);          /* RegisterMode: Automatic */
		put32(info + 12, 0x20U | 0x80000000U); /* AvailableDataClasses */
		put32(info + 16, 1);         /* CurrentCellularClass: GSM */
		write_pair(info, 20, &cur, "40445");
		write_pair(info, 28, &cur, g_operator);
		write_pair(info, 36, &cur, "");
		put32(info + 44, 0);         /* RegistrationFlag */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_PACKET_SERVICE: {
		put32(info + 0, 0);          /* NwError */
		put32(info + 4, 2);          /* PacketServiceState: Attached */
		put32(info + 8, 0x20U | 0x80000000U); /* HighestAvailableDataClass */
		/* UplinkSpeed (u64) = 100 Mbps, DownlinkSpeed (u64) = 400 Mbps */
		put32(info + 12, 100000000U); put32(info + 16, 0);
		put32(info + 20, 400000000U); put32(info + 24, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 28);
		break;
	}
	case CID_SIGNAL_STATE: {
		put32(info + 0, 28); /* Rssi (good) */
		put32(info + 4, 99); /* ErrorRate unknown */
		put32(info + 8, 5);  /* SignalStrengthInterval */
		put32(info + 12, 5); /* RssiThreshold */
		put32(info + 16, 99);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 20);
		break;
	}
	case CID_CONNECT: {
		uint32_t sess = 0;
		if (in_len >= 4) sess = get32(in);
		if (cmd_type == 1 && in_len >= 8) {
			uint32_t act = get32(in + 4);
			g_connected = (act == 1) ? 1U : 0U;
			fprintf(stderr, "gnm_mbimd: CONNECT sess=%u act=%u -> g_connected=%u\n", sess, act, g_connected);
		}
		put32(info + 0, sess);
		put32(info + 4, g_connected ? 1U : 3U); /* 1=Activated, 3=Deactivated */
		put32(info + 8, 0);  /* VoiceCallState: None */
		put32(info + 12, 1); /* IPType: IPv4 */
		memcpy(info + 16, UUID_CONTEXT_INTERNET, 16);
		put32(info + 32, 0); /* NwError */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 36);
		break;
	}
	case CID_IP_CONFIGURATION: {
		/* MBIM_IP_CONFIGURATION_INFO fixed part = 60 bytes */
		uint32_t cur = 60;
		uint32_t dns_cnt = g_dns2 ? 2U : (g_dns1 ? 1U : 0U);
		put32(info + 0, 0);          /* SessionId */
		put32(info + 4, 0x0FU);      /* IPv4ConfigurationAvailable: Addr|GW|DNS|MTU */
		put32(info + 8, 0x00U);      /* IPv6ConfigurationAvailable: none */
		/* IPv4AddressCount = 1, IPv4AddressOffset -> array of MBIM_IPV4_ELEMENT (8 bytes each) */
		put32(info + 12, 1);
		put32(info + 16, cur);
		put32(info + cur, 24); /* OnLinkPrefixLength */
		memcpy(info + cur + 4, &g_client_ip, 4);
		cur += 8;
		/* IPv6AddressCount=0, Offset=0 */
		put32(info + 20, 0);
		put32(info + 24, 0);
		/* IPv4GatewayOffset */
		put32(info + 28, cur);
		memcpy(info + cur, &g_gw_ip, 4);
		cur += 4;
		/* IPv6GatewayOffset = 0 */
		put32(info + 32, 0);
		/* IPv4DnsServerCount, IPv4DnsServerOffset */
		put32(info + 36, dns_cnt);
		put32(info + 40, dns_cnt ? cur : 0);
		if (g_dns1) { memcpy(info + cur, &g_dns1, 4); cur += 4; }
		if (g_dns2) { memcpy(info + cur, &g_dns2, 4); cur += 4; }
		/* IPv6DnsServerCount=0, Offset=0 */
		put32(info + 44, 0);
		put32(info + 48, 0);
		/* IPv4Mtu, IPv6Mtu */
		put32(info + 52, 1500);
		put32(info + 56, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_DEVICE_SERVICES: {
		/* Advertise Basic Connect service */
		static const uint32_t cids[] = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 15, 16, 19 };
		uint32_t n = sizeof(cids) / sizeof(cids[0]);
		put32(info + 0, 1);  /* DeviceServicesCount */
		put32(info + 4, 1);  /* MaxDssSessions */
		/* OL_PAIR_LIST at offset 8 -> 1 pair (offset, len) */
		uint32_t svc_off = 16;
		uint32_t svc_len = 28 + 4 * n;
		put32(info + 8, svc_off);
		put32(info + 12, svc_len);
		memcpy(info + svc_off, UUID_BASIC_CONNECT, 16);
		put32(info + svc_off + 16, 0); /* DssPayload */
		put32(info + svc_off + 20, 0); /* MaxDssInstances */
		put32(info + svc_off + 24, n); /* CidCount */
		for (uint32_t i = 0; i < n; i++)
			put32(info + svc_off + 28 + 4 * i, cids[i]);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, svc_off + svc_len);
		break;
	}
	default:
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

int main(int argc, char **argv) {
	if (argc < 4) {
		fprintf(stderr, "Usage: %s <client_ip> <gw_ip> <dns1> [dns2] [operator]\n", argv[0]);
		return 1;
	}
	inet_pton(AF_INET, argv[1], &g_client_ip);
	inet_pton(AF_INET, argv[2], &g_gw_ip);
	inet_pton(AF_INET, argv[3], &g_dns1);
	if (argc >= 5 && argv[4][0]) inet_pton(AF_INET, argv[4], &g_dns2);
	if (argc >= 6 && argv[5][0]) g_operator = argv[5];

	signal(SIGINT, on_sig);
	signal(SIGTERM, on_sig);

	int fd = open(MBIM_DEV, O_RDWR);
	if (fd < 0) {
		fprintf(stderr, "gnm_mbimd: open(%s) failed: %s\n", MBIM_DEV, strerror(errno));
		return 2;
	}
	fprintf(stderr, "gnm_mbimd: listening on %s (client=%s gw=%s dns1=%s)\n",
		MBIM_DEV, argv[1], argv[2], argv[3]);

	uint8_t buf[MBIM_MAX_MSG];
	while (!g_stop) {
		struct pollfd pfd = { .fd = fd, .events = POLLIN };
		int pr = poll(&pfd, 1, 500);
		if (pr < 0) {
			if (errno == EINTR) continue;
			break;
		}
		if (pr == 0 || !(pfd.revents & POLLIN)) continue;

		ssize_t n = read(fd, buf, sizeof(buf));
		if (n < 12) continue;

		uint32_t mtype = get32(buf + 0);
		uint32_t tid   = get32(buf + 8);

		if (mtype == MBIM_OPEN_MSG) {
			fprintf(stderr, "gnm_mbimd: OPEN tid=%u\n", tid);
			send_open_done(fd, tid, MBIM_STATUS_SUCCESS);
		} else if (mtype == MBIM_CLOSE_MSG) {
			fprintf(stderr, "gnm_mbimd: CLOSE tid=%u\n", tid);
			send_close_done(fd, tid);
		} else if (mtype == MBIM_COMMAND_MSG && n >= 44) {
			const uint8_t *uuid = buf + 20;
			uint32_t cid      = get32(buf + 36);
			uint32_t cmd_type = get32(buf + 40);
			uint32_t in_len   = (n >= 48) ? get32(buf + 44) : 0;
			const uint8_t *in = (n >= 48) ? (buf + 48) : NULL;
			if (memcmp(uuid, UUID_BASIC_CONNECT, 16) == 0) {
				fprintf(stderr, "gnm_mbimd: CMD BASIC_CONNECT cid=%u type=%u tid=%u\n", cid, cmd_type, tid);
				handle_basic_connect(fd, tid, cid, cmd_type, in, in_len);
			} else {
				fprintf(stderr, "gnm_mbimd: CMD UNKNOWN_UUID cid=%u tid=%u\n", cid, tid);
				send_cmd_done(fd, tid, uuid, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
			}
		}
	}

	close(fd);
	return 0;
}
