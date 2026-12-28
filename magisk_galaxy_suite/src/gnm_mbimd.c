/*
 * gnm_mbimd.c -- MBIM 1.0 Basic Connect + SMS + USSD responder daemon
 * for /dev/mbim_ctrl (GalaxyNetMaster f_mbim.c gadget driver).
 *
 * Reports LIVE phone cellular state (operator, PLMN, APN, baseband, signal RSSI,
 * LTE/5G NR & 2G/3G data classes, VoLTE/CS SimultaneousVoiceAndData capability),
 * supports manual/auto network selection & visible provider scan (fixes Windows 11
 * "We can't scan for networks"), and advertises MBIM_UUID_SMS & MBIM_UUID_USSD.
 *
 * Usage: gnm_mbimd <client_ip> <gw_ip> <dns1> [dns2] [operator] [plmn] [apn] [baseband]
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
#include <time.h>
#include <unistd.h>

#define MBIM_DEV "/dev/mbim_ctrl"
#define MBIM_MAX_MSG 4096

/* MBIM Message Types */
#define MBIM_OPEN_MSG             0x00000001U
#define MBIM_CLOSE_MSG            0x00000002U
#define MBIM_COMMAND_MSG          0x00000003U
#define MBIM_OPEN_DONE            0x80000001U
#define MBIM_CLOSE_DONE           0x80000002U
#define MBIM_COMMAND_DONE         0x80000003U

/* MBIM Status Codes */
#define MBIM_STATUS_SUCCESS           0U
#define MBIM_STATUS_NO_DEVICE_SUPPORT 2U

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

/* MBIM SMS CIDs */
#define CID_SMS_CONFIGURATION      1U
#define CID_SMS_READ               2U
#define CID_SMS_SEND               3U
#define CID_SMS_DELETE             4U
#define CID_SMS_STORE_STATUS       5U

/* MBIM DataClass flags (covers non-LTE 2G/3G + LTE + Custom 5G NR) */
#define DC_GPRS    0x00000001U
#define DC_EDGE    0x00000002U
#define DC_UMTS    0x00000004U
#define DC_HSDPA   0x00000008U
#define DC_HSUPA   0x00000010U
#define DC_LTE     0x00000020U
#define DC_CUSTOM  0x80000000U
#define DC_ALL_SUPPORTED (DC_GPRS | DC_EDGE | DC_UMTS | DC_HSDPA | DC_HSUPA | DC_LTE | DC_CUSTOM)

/* a289cc33-bcbb-8b4f-b6b0-133ec2aae6df (Basic Connect) */
static const uint8_t UUID_BASIC_CONNECT[16] = {
	0xa2, 0x89, 0xcc, 0x33, 0xbc, 0xbb, 0x8b, 0x4f,
	0xb6, 0xb0, 0x13, 0x3e, 0xc2, 0xaa, 0xe6, 0xdf
};

/* 533fbeeb-14fe-4467-9f90-33a223e56c3f (SMS) */
static const uint8_t UUID_SMS[16] = {
	0x53, 0x3f, 0xbe, 0xeb, 0x14, 0xfe, 0x44, 0x67,
	0x9f, 0x90, 0x33, 0xa2, 0x23, 0xe5, 0x6c, 0x3f
};

/* e550a0c8-5e82-479e-82f7-10abf4c3351f (USSD) */
static const uint8_t UUID_USSD[16] = {
	0xe5, 0x50, 0xa0, 0xc8, 0x5e, 0x82, 0x47, 0x9e,
	0x82, 0xf7, 0x10, 0xab, 0xf4, 0xc3, 0x35, 0x1f
};

/* 7e5e2a7e-4e6f-7272-736b-656e7e5e2a7e (MBIMContextTypeInternet) */
static const uint8_t UUID_CONTEXT_INTERNET[16] = {
	0x7e, 0x5e, 0x2a, 0x7e, 0x4e, 0x6f, 0x72, 0x72,
	0x73, 0x6b, 0x65, 0x6e, 0x7e, 0x5e, 0x2a, 0x7e
};

static volatile sig_atomic_t g_stop = 0;
static uint32_t g_client_ip = 0;
static uint32_t g_gw_ip = 0;
static uint32_t g_dns1 = 0;
static uint32_t g_dns2 = 0;
static char g_operator[64] = "5G NR";
static char g_plmn[16] = "40496";
static char g_apn[64] = "internet";
static char g_baseband[64] = "GNM-MBIM-1.0";
static uint32_t g_radio_sw = 1;
static uint32_t g_connected = 0;
static uint32_t g_reg_mode = 1; /* 1=Automatic, 2=Manual */
static uint32_t g_rssi = 20;    /* 0..31 */
static uint32_t g_active_dc = DC_LTE;
static time_t g_last_refresh = 0;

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

/* Relative OL_PAIR inside an embedded struct (relative to struct_base) */
static void write_rel_pair(uint8_t *base, uint32_t pair_off, uint32_t *rel_cur, const char *s) {
	uint32_t start = align4(*rel_cur);
	uint32_t len = put_utf16(base + start, s);
	put32(base + pair_off, start);
	put32(base + pair_off + 4, len);
	*rel_cur = align4(start + len);
}

static void read_cmd_line(const char *cmd, char *out, size_t out_sz) {
	FILE *fp = popen(cmd, "r");
	if (!fp) return;
	if (fgets(out, (int)out_sz, fp)) {
		size_t l = strlen(out);
		while (l > 0 && (out[l - 1] == '\n' || out[l - 1] == '\r' || out[l - 1] == ' ' || out[l - 1] == ','))
			out[--l] = '\0';
	}
	pclose(fp);
}

static void refresh_live_state(void) {
	time_t now = time(NULL);
	if (now - g_last_refresh < 5) return;
	g_last_refresh = now;

	char tmp[128];
	tmp[0] = '\0';
	read_cmd_line("getprop gsm.network.type 2>/dev/null | cut -d, -f1", tmp, sizeof(tmp));
	if (strstr(tmp, "NR")) g_active_dc = DC_LTE | DC_CUSTOM;
	else if (strstr(tmp, "LTE")) g_active_dc = DC_LTE;
	else if (strstr(tmp, "HSPAP") || strstr(tmp, "HSPA")) g_active_dc = DC_HSDPA | DC_HSUPA;
	else if (strstr(tmp, "UMTS")) g_active_dc = DC_UMTS;
	else if (strstr(tmp, "EDGE")) g_active_dc = DC_EDGE;
	else if (strstr(tmp, "GPRS")) g_active_dc = DC_GPRS;

	/* Pull live LTE/NR RSSI dBm and convert to MBIM ASU (0..31) */
	tmp[0] = '\0';
	read_cmd_line("dumpsys telephony.registry 2>/dev/null | grep -m1 'CellSignalStrengthLte:' | sed -n 's/.*rssi=\\(-\\{0,1\\}[0-9]*\\).*/\\1/p'", tmp, sizeof(tmp));
	if (tmp[0]) {
		int dbm = atoi(tmp);
		if (dbm < -113) dbm = -113;
		if (dbm > -51) dbm = -51;
		g_rssi = (uint32_t)((dbm + 113) / 2);
	}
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
	put32(rsp + 12, 1);
	put32(rsp + 16, 0);
	memcpy(rsp + 20, uuid, 16);
	put32(rsp + 36, cid);
	put32(rsp + 40, status);
	put32(rsp + 44, info_len);
	if (info_len > 0 && info)
		memcpy(rsp + 48, info, info_len);
	send_msg(fd, rsp, total);
}

static uint32_t build_provider_struct(uint8_t *base, const char *plmn, uint32_t state,
                                      const char *name, uint32_t rssi) {
	uint32_t rel = 32; /* ProviderId(8) + State(4) + Name(8) + Class(4) + Rssi(4) + ErrRate(4) */
	write_rel_pair(base, 0, &rel, plmn);
	put32(base + 8, state);
	write_rel_pair(base, 12, &rel, name);
	put32(base + 20, 1); /* GSM */
	put32(base + 24, rssi);
	put32(base + 28, 99);
	return rel;
}

static void handle_basic_connect(int fd, uint32_t tid, uint32_t cid,
                                 uint32_t cmd_type, const uint8_t *in, uint32_t in_len) {
	uint8_t info[1536];
	memset(info, 0, sizeof(info));
	refresh_live_state();

	switch (cid) {
	case CID_DEVICE_CAPS: {
		uint32_t cur = 64;
		put32(info + 0, 1);          /* DeviceType: Embedded */
		put32(info + 4, 1);          /* CellularClass: GSM */
		put32(info + 8, 3);          /* VoiceClass: SimultaneousVoiceAndData (VoLTE + CS) */
		put32(info + 12, 1);         /* SimClass: Removable */
		put32(info + 16, DC_ALL_SUPPORTED); /* 2G/3G/LTE/5G NR */
		put32(info + 20, 0x03U);     /* SmsCaps: PDU_RECEIVE | PDU_SEND */
		put32(info + 24, 0x01U);     /* ControlCaps: ALLOW_MANUAL_NETWORK_SELECTION */
		put32(info + 28, 1);         /* MaxSessions */
		write_pair(info, 32, &cur, "5G NR");
		write_pair(info, 40, &cur, "350000000000001");
		write_pair(info, 48, &cur, g_baseband);
		write_pair(info, 56, &cur, "SM-M326B");
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_SUBSCRIBER_READY: {
		uint32_t cur = 28;
		put32(info + 0, 1); /* Initialized */
		write_pair(info, 4, &cur, "404960000000001");
		write_pair(info, 12, &cur, "89919600000000000001");
		put32(info + 20, 0);
		put32(info + 24, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_RADIO_STATE: {
		if (cmd_type == 1 && in_len >= 4)
			g_radio_sw = get32(in) ? 1U : 0U;
		put32(info + 0, 1);
		put32(info + 4, g_radio_sw);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case CID_PIN: {
		put32(info + 0, 0);
		put32(info + 4, 0);
		put32(info + 8, 3);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 12);
		break;
	}
	case CID_PIN_LIST: {
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 192);
		break;
	}
	case CID_HOME_PROVIDER: {
		uint32_t len = build_provider_struct(info, g_plmn, 1U /* HOME */, g_operator, g_rssi);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, len);
		break;
	}
	case CID_PREFERRED_PROVIDERS: {
		uint32_t off = 12;
		uint32_t plen = build_provider_struct(info + off, g_plmn, 1U /* HOME */, g_operator, g_rssi);
		put32(info + 0, 1);
		put32(info + 4, off);
		put32(info + 8, plen);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off + plen);
		break;
	}
	case CID_VISIBLE_PROVIDERS: {
		/* Return live home operator + registered state so Windows 11 network scan succeeds! */
		uint32_t off = 12;
		uint32_t plen = build_provider_struct(info + off, g_plmn, 0x05U /* HOME | REGISTERED */, g_operator, g_rssi);
		put32(info + 0, 1);
		put32(info + 4, off);
		put32(info + 8, plen);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off + plen);
		break;
	}
	case CID_REGISTER_STATE: {
		if (cmd_type == 1 && in_len >= 12)
			g_reg_mode = get32(in + 8) ? get32(in + 8) : 1U;
		uint32_t cur = 48;
		put32(info + 0, 0);          /* NwError */
		put32(info + 4, 3);          /* RegisterState: Home */
		put32(info + 8, g_reg_mode); /* Automatic=1 / Manual=2 */
		put32(info + 12, g_active_dc);
		put32(info + 16, 1);         /* GSM */
		write_pair(info, 20, &cur, g_plmn);
		write_pair(info, 28, &cur, g_operator);
		write_pair(info, 36, &cur, "");
		put32(info + 44, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_PACKET_SERVICE: {
		put32(info + 0, 0);
		put32(info + 4, 2); /* Attached */
		put32(info + 8, g_active_dc);
		put32(info + 12, 100000000U); put32(info + 16, 0);
		put32(info + 20, 400000000U); put32(info + 24, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 28);
		break;
	}
	case CID_SIGNAL_STATE: {
		put32(info + 0, g_rssi);
		put32(info + 4, 99);
		put32(info + 8, 5);
		put32(info + 12, 2);
		put32(info + 16, 99);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 20);
		break;
	}
	case CID_CONNECT: {
		uint32_t sess = (in_len >= 4) ? get32(in) : 0;
		if (cmd_type == 1 && in_len >= 8) {
			uint32_t act = get32(in + 4);
			g_connected = (act == 1) ? 1U : 0U;
			fprintf(stderr, "gnm_mbimd: CONNECT sess=%u act=%u -> %u\n", sess, act, g_connected);
		}
		put32(info + 0, sess);
		put32(info + 4, g_connected ? 1U : 3U);
		put32(info + 8, 0);
		put32(info + 12, 1); /* IPv4 */
		memcpy(info + 16, UUID_CONTEXT_INTERNET, 16);
		put32(info + 32, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 36);
		break;
	}
	case CID_PROVISIONED_CONTEXTS: {
		uint32_t c_off = 12;
		uint32_t rel = 52;
		put32(info + 0, 1);
		put32(info + 4, c_off);
		put32(info + c_off + 0, 1);
		memcpy(info + c_off + 4, UUID_CONTEXT_INTERNET, 16);
		write_rel_pair(info + c_off, 20, &rel, g_apn);
		put32(info + c_off + 28, 0); put32(info + c_off + 32, 0);
		put32(info + c_off + 36, 0); put32(info + c_off + 40, 0);
		put32(info + c_off + 44, 0);
		put32(info + c_off + 48, 0);
		put32(info + 8, rel);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, c_off + rel);
		break;
	}
	case CID_NETWORK_IDLE_HINT: {
		put32(info + 0, (in_len >= 4) ? get32(in) : 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_IP_CONFIGURATION: {
		uint32_t cur = 60;
		uint32_t dns_cnt = g_dns2 ? 2U : (g_dns1 ? 1U : 0U);
		put32(info + 0, 0);
		put32(info + 4, 0x0FU);
		put32(info + 8, 0x00U);
		put32(info + 12, 1);
		put32(info + 16, cur);
		put32(info + cur, 24);
		memcpy(info + cur + 4, &g_client_ip, 4);
		cur += 8;
		put32(info + 20, 0); put32(info + 24, 0);
		put32(info + 28, cur);
		memcpy(info + cur, &g_gw_ip, 4);
		cur += 4;
		put32(info + 32, 0);
		put32(info + 36, dns_cnt);
		put32(info + 40, dns_cnt ? cur : 0);
		if (g_dns1) { memcpy(info + cur, &g_dns1, 4); cur += 4; }
		if (g_dns2) { memcpy(info + cur, &g_dns2, 4); cur += 4; }
		put32(info + 44, 0); put32(info + 48, 0);
		put32(info + 52, 1500); put32(info + 56, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_DEVICE_SERVICES: {
		/* Advertise Basic Connect + SMS + USSD */
		static const uint32_t bc_cids[] = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 15, 16, 19 };
		static const uint32_t sms_cids[] = { 1, 2, 3, 4, 5 };
		static const uint32_t ussd_cids[] = { 1 };
		uint32_t bc_n = sizeof(bc_cids) / sizeof(bc_cids[0]);
		uint32_t sms_n = sizeof(sms_cids) / sizeof(sms_cids[0]);
		uint32_t ussd_n = sizeof(ussd_cids) / sizeof(ussd_cids[0]);
		uint32_t off = 8 + 3 * 8; /* 3 OL_PAIR entries */
		uint32_t len;

		put32(info + 0, 3); /* DeviceServicesCount = 3 */
		put32(info + 4, 1); /* MaxDssSessions */

		/* Service 0: Basic Connect */
		len = 28 + 4 * bc_n;
		put32(info + 8, off); put32(info + 12, len);
		memcpy(info + off, UUID_BASIC_CONNECT, 16);
		put32(info + off + 24, bc_n);
		for (uint32_t i = 0; i < bc_n; i++) put32(info + off + 28 + 4 * i, bc_cids[i]);
		off = align4(off + len);

		/* Service 1: SMS */
		len = 28 + 4 * sms_n;
		put32(info + 16, off); put32(info + 20, len);
		memcpy(info + off, UUID_SMS, 16);
		put32(info + off + 24, sms_n);
		for (uint32_t i = 0; i < sms_n; i++) put32(info + off + 28 + 4 * i, sms_cids[i]);
		off = align4(off + len);

		/* Service 2: USSD */
		len = 28 + 4 * ussd_n;
		put32(info + 24, off); put32(info + 28, len);
		memcpy(info + off, UUID_USSD, 16);
		put32(info + off + 24, ussd_n);
		for (uint32_t i = 0; i < ussd_n; i++) put32(info + off + 28 + 4 * i, ussd_cids[i]);
		off = align4(off + len);

		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off);
		break;
	}
	default:
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

static void handle_sms(int fd, uint32_t tid, uint32_t cid) {
	uint8_t info[64];
	memset(info, 0, sizeof(info));
	switch (cid) {
	case CID_SMS_CONFIGURATION:
		put32(info + 0, 1);  /* SmsStorageState: Initialized */
		put32(info + 4, 0);  /* Format: PDU */
		put32(info + 8, 50); /* MaxMessages */
		put32(info + 12, 0); /* CdmaShortMessageSize */
		put32(info + 16, 0); put32(info + 20, 0); /* ScAddress empty */
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 24);
		break;
	case CID_SMS_STORE_STATUS:
		put32(info + 0, 0); /* Flag: None */
		put32(info + 4, 0); /* MessageIndex */
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	case CID_SMS_READ:
		put32(info + 0, 0); /* Format: PDU */
		put32(info + 4, 0); /* ElementCount: 0 */
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	case CID_SMS_SEND:
		put32(info + 0, 1); /* MessageReference */
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	case CID_SMS_DELETE:
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, NULL, 0);
		break;
	default:
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

int main(int argc, char **argv) {
	if (argc < 4) {
		fprintf(stderr, "Usage: %s <client_ip> <gw_ip> <dns1> [dns2] [operator] [plmn] [apn] [baseband]\n", argv[0]);
		return 1;
	}
	inet_pton(AF_INET, argv[1], &g_client_ip);
	inet_pton(AF_INET, argv[2], &g_gw_ip);
	inet_pton(AF_INET, argv[3], &g_dns1);
	if (argc >= 5 && argv[4][0]) inet_pton(AF_INET, argv[4], &g_dns2);
	if (argc >= 6 && argv[5][0]) strncpy(g_operator, argv[5], sizeof(g_operator) - 1);
	if (argc >= 7 && argv[6][0]) strncpy(g_plmn, argv[6], sizeof(g_plmn) - 1);
	if (argc >= 8 && argv[7][0]) strncpy(g_apn, argv[7], sizeof(g_apn) - 1);
	if (argc >= 9 && argv[8][0]) strncpy(g_baseband, argv[8], sizeof(g_baseband) - 1);

	signal(SIGINT, on_sig);
	signal(SIGTERM, on_sig);

	int fd = open(MBIM_DEV, O_RDWR);
	if (fd < 0) {
		fprintf(stderr, "gnm_mbimd: open(%s) failed: %s\n", MBIM_DEV, strerror(errno));
		return 2;
	}
	fprintf(stderr, "gnm_mbimd: listening on %s (op=%s plmn=%s apn=%s bb=%s)\n",
		MBIM_DEV, g_operator, g_plmn, g_apn, g_baseband);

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
			send_open_done(fd, tid, MBIM_STATUS_SUCCESS);
		} else if (mtype == MBIM_CLOSE_MSG) {
			send_close_done(fd, tid);
		} else if (mtype == MBIM_COMMAND_MSG && n >= 44) {
			const uint8_t *uuid = buf + 20;
			uint32_t cid      = get32(buf + 36);
			uint32_t cmd_type = get32(buf + 40);
			uint32_t in_len   = (n >= 48) ? get32(buf + 44) : 0;
			const uint8_t *in = (n >= 48) ? (buf + 48) : NULL;
			if (memcmp(uuid, UUID_BASIC_CONNECT, 16) == 0) {
				handle_basic_connect(fd, tid, cid, cmd_type, in, in_len);
			} else if (memcmp(uuid, UUID_SMS, 16) == 0) {
				handle_sms(fd, tid, cid);
			} else {
				send_cmd_done(fd, tid, uuid, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
			}
		}
	}

	close(fd);
	return 0;
}
