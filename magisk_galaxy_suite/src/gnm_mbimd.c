/*
 * gnm_mbimd.c -- MBIM 1.0 + MBIMEx 2.0/3.0/4.0 responder daemon
 * for /dev/mbim_ctrl (GalaxyNetMaster f_mbim.c gadget driver).
 *
 * Implements:
 *   - MBIM_UUID_BASIC_CONNECT (1.0 + V2 5G NSA/SA Extensions: PreferredDataClasses, RSRP/SNR)
 *   - MBIM_UUID_BASIC_CONNECT_EXTENSIONS (CID 5 SYS_CAPS, CID 7 SLOT_MAPPINGS,
 *     CID 8 SLOT_INFO_STATUS, CID 15 MBIM_CID_VERSION up to 0x0400)
 *   - MBIM_UUID_SMS & MBIM_UUID_USSD
 *
 * Usage: gnm_mbimd <client_ip> <gw_ip> <dns1> [dns2] [operator] [plmn] [apn] [baseband] [max_ext_hex]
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
#include <sys/stat.h>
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
#define MBIM_INDICATE_STATUS_MSG  0x80000007U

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
#define CID_SUBSCRIBE_LIST         19U
#define CID_PACKET_STATISTICS      20U
#define CID_NETWORK_IDLE_HINT      21U
#define CID_EMERGENCY_MODE         22U
#define CID_IP_PACKET_FILTERS      23U
#define CID_MULTICARRIER_PROVIDERS 24U

/* MBIM Basic Connect Extensions CIDs */
#define MS_CID_PROVISIONED_CONTEXT_V2   1U
#define MS_CID_NETWORK_BLACKLIST        2U
#define MS_CID_LTE_ATTACH_CONFIG        3U
#define MS_CID_LTE_ATTACH_STATUS        4U
#define MS_CID_SYS_CAPS                 5U
#define MS_CID_DEVICE_CAPS_V2           6U
#define MS_CID_DEVICE_SLOT_MAPPINGS     7U
#define MS_CID_SLOT_INFO_STATUS         8U
#define MS_CID_PCO                      9U
#define MS_CID_DEVICE_RESET             10U
#define MS_CID_BASE_STATIONS_INFO       11U
#define MS_CID_LOCATION_INFO_STATUS     12U
#define MS_CID_VERSION                  15U
#define MS_CID_MODEM_CONFIGURATION      16U
#define MS_CID_REGISTRATION_PARAMETERS  17U
#define MS_CID_WAKE_REASON              18U

/* MBIM SMS CIDs */
#define CID_SMS_CONFIGURATION      1U
#define CID_SMS_READ               2U
#define CID_SMS_SEND               3U
#define CID_SMS_DELETE             4U
#define CID_SMS_STORE_STATUS       5U

/* MBIM DataClass flags (MBIM 1.0 + MBIMEx 2.0 5G NSA/SA) */
#define DC_GPRS    0x00000001U
#define DC_EDGE    0x00000002U
#define DC_UMTS    0x00000004U
#define DC_HSDPA   0x00000008U
#define DC_HSUPA   0x00000010U
#define DC_LTE     0x00000020U
#define DC_5G_NSA  0x00000040U
#define DC_5G_SA   0x00000080U
#define DC_CUSTOM  0x80000000U
#define DC_ALL_V1  (DC_GPRS | DC_EDGE | DC_UMTS | DC_HSDPA | DC_HSUPA | DC_LTE | DC_CUSTOM)
#define DC_ALL_V2  (DC_GPRS | DC_EDGE | DC_UMTS | DC_HSDPA | DC_HSUPA | DC_LTE | DC_5G_NSA | DC_5G_SA)

/* a289cc33-bcbb-8b4f-b6b0-133ec2aae6df (Basic Connect) */
static const uint8_t UUID_BASIC_CONNECT[16] = {
	0xa2, 0x89, 0xcc, 0x33, 0xbc, 0xbb, 0x8b, 0x4f,
	0xb6, 0xb0, 0x13, 0x3e, 0xc2, 0xaa, 0xe6, 0xdf
};

/* 3d01dcc5-fef5-4d05-0d3a-bef7058e9aaf (MS Basic Connect Extensions) */
static const uint8_t UUID_BASIC_CONNECT_EXT[16] = {
	0x3d, 0x01, 0xdc, 0xc5, 0xfe, 0xf5, 0x4d, 0x05,
	0x0d, 0x3a, 0xbe, 0xf7, 0x05, 0x8e, 0x9a, 0xaf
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

/* c2f6588e-f037-4bc9-8665-f4d44bd09367 (MS Low-Level UICC Access) */
static const uint8_t UUID_MS_UICC_LOW_LEVEL[16] = {
	0xc2, 0xf6, 0x58, 0x8e, 0xf0, 0x37, 0x4b, 0xc9,
	0x86, 0x65, 0xf4, 0xd4, 0x4b, 0xd0, 0x93, 0x67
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
static char g_baseband[64] = "GNM-MBIM-4.0";
static uint32_t g_radio_sw = 1;
static uint32_t g_connected = 0;
static uint32_t g_reg_mode = 1;
static uint32_t g_mtu = 1500;
static uint32_t g_has_ipv6 = 0;
static uint32_t g_active_ip_type = 1; /* 1=IPv4, 2=IPv6, 3=IPv4v6 */
static uint32_t g_active_slot = 0;
static uint8_t g_client_ip6[16] = { 0xfd, 0x00, 0x01, 0x88, 0,0,0,0, 0,0,0,0, 0,0,0, 0x02 };
static uint8_t g_gw_ip6[16]     = { 0xfd, 0x00, 0x01, 0x88, 0,0,0,0, 0,0,0,0, 0,0,0, 0x01 };

/* MBIMEx version negotiation state */
static uint16_t g_max_ext_ver = 0x0400; /* Default MBIMEx 4.0 (0x0400 descriptor, full V3/V4 + UICC/ATR) */
static uint16_t g_ext_ver = 0x0400;     /* Active negotiated version */

/* Live radio metrics */
static uint32_t g_rssi = 20;
static uint32_t g_lte_rsrp_code = 70; /* (-86 + 156) = 70 */
static uint32_t g_lte_snr_code = 72;  /* (13 + 23) * 2 = 72 */
static uint32_t g_nr_rsrp_code = 127; /* unknown until parsed */
static uint32_t g_nr_snr_code = 128;
static uint32_t g_has_nr = 0;
static uint32_t g_active_dc = DC_LTE;
static uint64_t g_dl_bps = 480000000ULL;
static uint64_t g_ul_bps = 480000000ULL;
static time_t g_last_refresh = 0;
static uint32_t g_pin_log_cnt = 0;

/* Dual-SIM live state (Slot 0 = SIM 1, Slot 1 = SIM 2) */
struct sim_slot_state {
	int loaded;
	int sub_id;
	char op[64];
	char plmn[16];
	char imsi[24];
	char iccid[24];
	uint32_t dc;
	uint32_t rssi;
	uint32_t has_nr;
};
static struct sim_slot_state g_sims[2] = {
	{ 1, 3, "Airtel",     "40496",  "404960000000002", "89919600000000000002", DC_LTE, 20, 0 },
	{ 1, 2, "Jio True5G", "405858", "405858000000002", "89918500000000000002", DC_LTE | DC_5G_NSA, 22, 1 },
};

static uint16_t get16(const uint8_t *p);
static void put32(uint8_t *p, uint32_t v);
static void write_pair(uint8_t *info, uint32_t pair_off, uint32_t *cursor, const char *s);
static void read_cmd_line(const char *cmd, char *out, size_t out_sz);
static void send_indicate(int fd, const uint8_t *uuid, uint32_t cid,
                          const uint8_t *info, uint32_t info_len);
static uint32_t build_provider_struct(uint8_t *base, const char *plmn, uint32_t state,
                                      const char *name, uint32_t rssi);
static volatile sig_atomic_t g_refresh_now = 0;
static time_t g_switch_grace_until = 0;

static uint32_t get_utf16_str(const uint8_t *src, uint32_t byte_len, char *dst, size_t dst_sz) {
	size_t o = 0;
	for (uint32_t i = 0; i + 1 < byte_len && o + 1 < dst_sz; i += 2) {
		uint16_t ch = get16(src + i);
		if (ch == 0) break;
		dst[o++] = (ch < 128) ? (char)ch : '?';
	}
	dst[o] = '\0';
	return (uint32_t)o;
}

static void refresh_dual_sim_info(void) {
	char tmp[512];
	read_cmd_line("getprop gsm.sim.state 2>/dev/null", tmp, sizeof(tmp));
	if (tmp[0]) {
		char *comma = strchr(tmp, ',');
		if (comma) {
			*comma = '\0';
			g_sims[0].loaded = (strcmp(tmp, "LOADED") == 0 || strcmp(tmp, "READY") == 0);
			g_sims[1].loaded = (strcmp(comma + 1, "LOADED") == 0 || strcmp(comma + 1, "READY") == 0);
		} else {
			g_sims[0].loaded = (strcmp(tmp, "LOADED") == 0 || strcmp(tmp, "READY") == 0);
		}
	}
	for (int s = 0; s < 2; s++) {
		char cmd[256];
		snprintf(cmd, sizeof(cmd), "getprop gsm.operator.alpha 2>/dev/null | cut -d, -f%d", s + 1);
		read_cmd_line(cmd, tmp, sizeof(tmp));
		if (tmp[0]) strncpy(g_sims[s].op, tmp, sizeof(g_sims[s].op) - 1);
		snprintf(cmd, sizeof(cmd), "getprop gsm.operator.numeric 2>/dev/null | cut -d, -f%d", s + 1);
		read_cmd_line(cmd, tmp, sizeof(tmp));
		if (tmp[0]) {
			strncpy(g_sims[s].plmn, tmp, sizeof(g_sims[s].plmn) - 1);
			snprintf(g_sims[s].imsi, sizeof(g_sims[s].imsi), "%s00000000%d", tmp, s + 1);
			g_sims[s].imsi[15] = '\0';
		}
		snprintf(cmd, sizeof(cmd), "dumpsys isub 2>/dev/null | grep '{id=' | grep 'simSlotIndex=%d' | head -n 1 | grep -oE '\\{id=[0-9]+'", s);
		read_cmd_line(cmd, tmp, sizeof(tmp));
		if (strncmp(tmp, "{id=", 4) == 0) g_sims[s].sub_id = atoi(tmp + 4);
		g_sims[s].rssi = g_rssi;
	}
}

static void emit_slot_changed_indications(int fd, int slot_changed, int dc_changed, int rssi_changed) {
	if (fd < 0) return;
	uint8_t ind[512];
	uint32_t cur;

	if (slot_changed) {
		/* MS_CID_DEVICE_SLOT_MAPPINGS (EXT cid=7) */
		memset(ind, 0, sizeof(ind));
		put32(ind + 0, 1);
		put32(ind + 4, 12);
		put32(ind + 8, 4);
		put32(ind + 12, g_active_slot);
		send_indicate(fd, UUID_BASIC_CONNECT_EXT, MS_CID_DEVICE_SLOT_MAPPINGS, ind, 16);

		/* MS_CID_SLOT_INFO_STATUS (EXT cid=8) for both slots */
		for (uint32_t s = 0; s < 2; s++) {
			memset(ind, 0, sizeof(ind));
			put32(ind + 0, s);
			put32(ind + 4, g_sims[s].loaded ? 5U : 1U);
			send_indicate(fd, UUID_BASIC_CONNECT_EXT, MS_CID_SLOT_INFO_STATUS, ind, 8);
		}

		/* CID_SUBSCRIBER_READY (BC cid=2) */
		memset(ind, 0, sizeof(ind));
		cur = (g_ext_ver >= 0x0400) ? 40 : 28;
		put32(ind + 0, g_sims[g_active_slot].loaded ? 1U : 0U);
		put32(ind + 4, 0x06);
		write_pair(ind, 8, &cur, g_sims[g_active_slot].imsi);
		write_pair(ind, 16, &cur, g_sims[g_active_slot].iccid);
		if (g_ext_ver >= 0x0400) {
			put32(ind + 32, g_active_slot);
			put32(ind + 36, g_sims[g_active_slot].loaded ? 5U : 1U);
		}
		send_indicate(fd, UUID_BASIC_CONNECT, CID_SUBSCRIBER_READY, ind, cur);

		/* CID_HOME_PROVIDER (BC cid=6) — updates Windows SIM / carrier display name! */
		memset(ind, 0, sizeof(ind));
		cur = build_provider_struct(ind, g_plmn, 1U, g_operator, g_rssi);
		send_indicate(fd, UUID_BASIC_CONNECT, CID_HOME_PROVIDER, ind, cur);
	}

	if (slot_changed || dc_changed) {
		/* CID_REGISTER_STATE (BC cid=9) */
		memset(ind, 0, sizeof(ind));
		cur = (g_ext_ver >= 0x0200) ? 52 : 48;
		put32(ind + 0, 0);
		put32(ind + 4, 3); /* Home */
		put32(ind + 8, g_reg_mode);
		put32(ind + 12, g_active_dc);
		put32(ind + 16, 1);
		write_pair(ind, 20, &cur, g_plmn);
		write_pair(ind, 28, &cur, g_operator);
		write_pair(ind, 36, &cur, "");
		if (g_ext_ver >= 0x0200) put32(ind + 48, g_active_dc);
		send_indicate(fd, UUID_BASIC_CONNECT, CID_REGISTER_STATE, ind, cur);

		/* CID_PACKET_SERVICE (BC cid=10) */
		memset(ind, 0, sizeof(ind));
		put32(ind + 0, 0);
		put32(ind + 4, 2); /* Attached */
		put32(ind + 8, g_has_nr ? ((g_active_dc & DC_5G_SA) ? DC_5G_SA : DC_5G_NSA) : g_active_dc);
		put32(ind + 12, (uint32_t)(g_ul_bps & 0xFFFFFFFFULL));
		put32(ind + 16, (uint32_t)(g_ul_bps >> 32));
		put32(ind + 20, (uint32_t)(g_dl_bps & 0xFFFFFFFFULL));
		put32(ind + 24, (uint32_t)(g_dl_bps >> 32));
		if (g_ext_ver >= 0x0300) {
			put32(ind + 28, g_has_nr ? 1U : 0U);
			put32(ind + 32, g_has_nr ? ((g_active_dc & DC_5G_SA) ? 0x00000002U : 0x00000001U) : 0U);
			send_indicate(fd, UUID_BASIC_CONNECT, CID_PACKET_SERVICE, ind, 48);
		} else if (g_ext_ver >= 0x0200) {
			put32(ind + 28, g_has_nr ? 1U : 0U);
			send_indicate(fd, UUID_BASIC_CONNECT, CID_PACKET_SERVICE, ind, 32);
		} else {
			send_indicate(fd, UUID_BASIC_CONNECT, CID_PACKET_SERVICE, ind, 28);
		}
	}

	if (slot_changed || dc_changed || rssi_changed) {
		/* CID_SIGNAL_STATE (BC cid=11) */
		memset(ind, 0, sizeof(ind));
		if (g_ext_ver >= 0x0200) {
			uint32_t is_sa = (g_has_nr && (g_active_dc & DC_5G_SA)) ? 1U : 0U;
			uint32_t off = 28;
			uint32_t count = is_sa ? 1U : (g_has_nr ? 2U : 1U);
			uint32_t rsrp_sz = 4 + count * 20;
			put32(ind + 0, g_rssi);
			put32(ind + 4, 99);
			put32(ind + 8, 5);
			put32(ind + 12, 2);
			put32(ind + 16, 99);
			put32(ind + 20, off);
			put32(ind + 24, rsrp_sz);
			put32(ind + off, count);
			uint32_t e = off + 4;
			if (is_sa) {
				put32(ind + e + 0, g_nr_rsrp_code);
				put32(ind + e + 4, g_nr_snr_code);
				put32(ind + e + 16, DC_5G_SA);
			} else {
				put32(ind + e + 0, g_lte_rsrp_code);
				put32(ind + e + 4, g_lte_snr_code);
				put32(ind + e + 16, DC_LTE);
				if (g_has_nr) {
					e += 20;
					put32(ind + e + 0, g_nr_rsrp_code);
					put32(ind + e + 4, g_nr_snr_code);
					put32(ind + e + 16, DC_5G_NSA);
				}
			}
			send_indicate(fd, UUID_BASIC_CONNECT, CID_SIGNAL_STATE, ind, off + rsrp_sz);
		} else {
			put32(ind + 0, g_rssi);
			put32(ind + 4, 99);
			put32(ind + 8, 5);
			put32(ind + 12, 2);
			put32(ind + 16, 99);
			send_indicate(fd, UUID_BASIC_CONNECT, CID_SIGNAL_STATE, ind, 20);
		}
	}
}

static int trigger_data_sim_switch(int fd, uint32_t target_slot) {
	if (target_slot > 1 || !g_sims[target_slot].loaded) return -1;
	char cmd[256], tmp[128];
	snprintf(cmd, sizeof(cmd),
		"sh /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh switch-sim %u >/dev/null 2>&1 &",
		target_slot);
	int rc = system(cmd);
	(void)rc;
	g_active_slot = target_slot;
	g_switch_grace_until = time(NULL) + 7;
	refresh_dual_sim_info();
	strncpy(g_operator, g_sims[target_slot].op, sizeof(g_operator) - 1);
	strncpy(g_plmn, g_sims[target_slot].plmn, sizeof(g_plmn) - 1);

	/* Immediately update data class for target slot so Windows updates name + LTE/5G right away */
	snprintf(cmd, sizeof(cmd), "getprop gsm.network.type 2>/dev/null | cut -d, -f%u", target_slot + 1);
	read_cmd_line(cmd, tmp, sizeof(tmp));
	if (strstr(tmp, "NR_SA")) { g_has_nr = 1; g_active_dc = (g_ext_ver >= 0x0200) ? DC_5G_SA : (DC_LTE | DC_CUSTOM); }
	else if (strstr(tmp, "NR")) { g_has_nr = 1; g_active_dc = (g_ext_ver >= 0x0200) ? (DC_LTE | DC_5G_NSA) : (DC_LTE | DC_CUSTOM); }
	else if (strstr(tmp, "LTE")) { g_has_nr = 0; g_active_dc = DC_LTE; }

	g_last_refresh = 0;
	fprintf(stderr, "gnm_mbimd: SIM switch requested -> slot=%u (%s / %s dc=0x%x nr=%u)\n",
		target_slot, g_operator, g_plmn, g_active_dc, g_has_nr);
	if (fd >= 0) emit_slot_changed_indications(fd, 1, 1, 1);
	return 0;
}

static void on_sig(int s) { (void)s; g_stop = 1; }
static void on_usr1(int s) { (void)s; g_refresh_now = 1; }

static void put16(uint8_t *p, uint16_t v) { p[0] = v & 0xff; p[1] = (v >> 8) & 0xff; }
static uint16_t get16(const uint8_t *p) { return (uint16_t)p[0] | ((uint16_t)p[1] << 8); }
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
	while (*s) { dst[n++] = (uint8_t)(*s++); dst[n++] = 0; }
	return n;
}

static void write_pair(uint8_t *info, uint32_t pair_off, uint32_t *cursor, const char *s) {
	uint32_t start = align4(*cursor);
	uint32_t len = put_utf16(info + start, s);
	put32(info + pair_off, start);
	put32(info + pair_off + 4, len);
	*cursor = align4(start + len);
}

static void write_rel_pair(uint8_t *base, uint32_t pair_off, uint32_t *rel_cur, const char *s) {
	uint32_t start = align4(*rel_cur);
	uint32_t len = put_utf16(base + start, s);
	put32(base + pair_off, start);
	put32(base + pair_off + 4, len);
	*rel_cur = align4(start + len);
}

static uint32_t write_tlv_wstr(uint8_t *buf, uint32_t off, const char *s) {
	uint32_t raw_len = put_utf16(buf + off + 8, s);
	uint32_t pad_len = (4U - (raw_len & 3U)) & 3U;
	put16(buf + off + 0, 10); /* MBIM_TLV_TYPE_WCHAR_STR */
	buf[off + 2] = 0;
	buf[off + 3] = (uint8_t)pad_len;
	put32(buf + off + 4, raw_len);
	return off + 8 + raw_len + pad_len;
}

static uint32_t write_tlv_u16tbl(uint8_t *buf, uint32_t off, const uint16_t *vals, uint32_t cnt) {
	uint32_t raw_len = cnt * 2U;
	uint32_t pad_len = (4U - (raw_len & 3U)) & 3U;
	put16(buf + off + 0, 11); /* MBIM_TLV_TYPE_UINT16_TBL */
	buf[off + 2] = 0;
	buf[off + 3] = (uint8_t)pad_len;
	put32(buf + off + 4, raw_len);
	for (uint32_t i = 0; i < cnt; i++)
		put16(buf + off + 8 + i * 2U, vals[i]);
	return off + 8 + raw_len + pad_len;
}

static void fmt_uuid(const uint8_t *u, char *out) {
	sprintf(out, "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
		u[0], u[1], u[2], u[3], u[4], u[5], u[6], u[7],
		u[8], u[9], u[10], u[11], u[12], u[13], u[14], u[15]);
}

static void read_cmd_line(const char *cmd, char *out, size_t out_sz) {
	out[0] = '\0';
	FILE *fp = popen(cmd, "r");
	if (!fp) return;
	if (fgets(out, (int)out_sz, fp)) {
		size_t l = strlen(out);
		while (l > 0 && (out[l - 1] == '\n' || out[l - 1] == '\r' || out[l - 1] == ' ' || out[l - 1] == ','))
			out[--l] = '\0';
	}
	pclose(fp);
}

static uint32_t encode_rsrp(int dbm) {
	if (dbm < -156) return 0;
	if (dbm > -31) return 126;
	return (uint32_t)(dbm + 156);
}

static uint32_t encode_snr(int db) {
	/* MBIMEx RSRP/SNR: 0 = -23 dB, 0.5 dB step, 127 = >= 40.5 dB */
	int v = (db + 23) * 2;
	if (v < 0) return 0;
	if (v > 127) return 127;
	return (uint32_t)v;
}

static uint32_t build_ip_config_info(uint8_t *info) {
	uint32_t cur = 60;
	uint32_t dns_cnt = g_dns2 ? 2U : (g_dns1 ? 1U : 0U);
	uint32_t v6_avail = g_has_ipv6 ? 0x03U : 0x00U;
	memset(info, 0, 256);
	put32(info + 0, 0);
	put32(info + 4, 0x0FU);      /* IPv4: Addr|GW|DNS|MTU */
	put32(info + 8, v6_avail);   /* IPv6: Addr|GW when dual-stack enabled */
	put32(info + 12, 1);
	put32(info + 16, cur);
	put32(info + cur, 24);
	memcpy(info + cur + 4, &g_client_ip, 4);
	cur += 8;
	if (g_has_ipv6) {
		put32(info + 20, 1);
		put32(info + 24, cur);
		put32(info + cur, 64);
		memcpy(info + cur + 4, g_client_ip6, 16);
		cur += 20;
	}
	put32(info + 28, cur);
	memcpy(info + cur, &g_gw_ip, 4);
	cur += 4;
	if (g_has_ipv6) {
		put32(info + 32, cur);
		memcpy(info + cur, g_gw_ip6, 16);
		cur += 16;
	}
	put32(info + 36, dns_cnt);
	put32(info + 40, dns_cnt ? cur : 0);
	if (g_dns1) { memcpy(info + cur, &g_dns1, 4); cur += 4; }
	if (g_dns2) { memcpy(info + cur, &g_dns2, 4); cur += 4; }
	put32(info + 52, g_mtu);
	put32(info + 56, g_has_ipv6 ? g_mtu : 0);
	return cur;
}

static void refresh_live_state_ex(int fd, int force, int emit_ind) {
	time_t now = time(NULL);
	if (!force && g_last_refresh != 0 && (now - g_last_refresh) < 2) return;
	g_last_refresh = now;

	uint32_t prev_slot = g_active_slot;
	char prev_op[64], prev_plmn[16];
	strncpy(prev_op, g_operator, sizeof(prev_op) - 1); prev_op[sizeof(prev_op) - 1] = '\0';
	strncpy(prev_plmn, g_plmn, sizeof(prev_plmn) - 1); prev_plmn[sizeof(prev_plmn) - 1] = '\0';
	uint32_t prev_dc = g_active_dc;
	uint32_t prev_nr = g_has_nr;
	uint32_t prev_rssi = g_rssi;
	uint64_t prev_dl = g_dl_bps;
	uint32_t prev_dns1 = g_dns1, prev_dns2 = g_dns2, prev_mtu = g_mtu;

	/* Pull live DNS/MTU/APN written by gnm_usb_mbim_ctl.sh hot-reload on SIM switch! */
	FILE *cf = fopen("/data/local/tmp/galaxy_suite_mbim_live.cfg", "r");
	if (cf) {
		char line[256];
		if (fgets(line, sizeof(line), cf)) {
			line[strcspn(line, "\r\n")] = '\0';
			char *toks[7] = {0};
			int ti = 0;
			char *p = line;
			toks[ti++] = p;
			while (*p && ti < 7) {
				if (*p == '|') { *p = '\0'; toks[ti++] = p + 1; }
				p++;
			}
			if (toks[0] && toks[0][0]) inet_pton(AF_INET, toks[0], &g_dns1);
			if (toks[1] && toks[1][0]) inet_pton(AF_INET, toks[1], &g_dns2);
			else if (toks[0] && toks[0][0]) g_dns2 = 0;
			if (toks[2] && toks[2][0]) {
				int lm = atoi(toks[2]);
				if (lm >= 1280 && lm <= 1500) g_mtu = (uint32_t)lm;
			}
			if (toks[3] && toks[3][0]) {
				strncpy(g_apn, toks[3], sizeof(g_apn) - 1);
				g_apn[sizeof(g_apn) - 1] = '\0';
			}
		}
		fclose(cf);
	}

	char tmp[512];
	/* Read live mbim0 MTU and IPv6 availability (set by gnm_usb_mbim_ctl.sh) */
	FILE *mf = fopen("/sys/class/net/mbim0/mtu", "r");
	if (mf) {
		int m = 0;
		if (fscanf(mf, "%d", &m) == 1 && m >= 1280 && m <= 1500) g_mtu = (uint32_t)m;
		fclose(mf);
	}
	read_cmd_line("/system/bin/ip -6 addr show dev mbim0 scope global 2>/dev/null | grep -m1 'inet6 fd00:188::'", tmp, sizeof(tmp));
	g_has_ipv6 = (tmp[0] != '\0') ? 1U : 0U;

	/* Parse active cellular INTERNET NetworkAgentInfo for accurate Dual-SIM + APN + BW */
	read_cmd_line("dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'INTERNET' | grep 'CONNECTED' | head -n 1 | grep -oE 'InterfaceName: [^ ]+|Link(Up|Dn)Bandwidth>=[0-9]+Kbps|mSubId = [0-9]+' | tr '\\n' ' '", tmp, sizeof(tmp));
	char active_if[24] = "rmnet0";
	int active_sub = 0;
	if (tmp[0]) {
		char *p;
		if ((p = strstr(tmp, "InterfaceName: ")) != NULL) {
			size_t k = 0;
			p += 15;
			while (*p && *p != ' ' && k < sizeof(active_if) - 1) active_if[k++] = *p++;
			active_if[k] = '\0';
		}
		if ((p = strstr(tmp, "mSubId = ")) != NULL) active_sub = atoi(p + 9);
		if ((p = strstr(tmp, "LinkDnBandwidth>=")) != NULL) {
			uint64_t kbps = strtoull(p + 17, NULL, 10);
			if (kbps > 1000 && kbps < 10000000ULL) g_dl_bps = kbps * 1000ULL;
		}
		if ((p = strstr(tmp, "LinkUpBandwidth>=")) != NULL) {
			uint64_t kbps = strtoull(p + 17, NULL, 10);
			if (kbps > 500 && kbps < 5000000ULL) g_ul_bps = kbps * 1000ULL;
		}
	}
	if (now >= g_switch_grace_until) {
		if (active_sub > 0) {
			char scmd[160];
			snprintf(scmd, sizeof(scmd), "dumpsys isub 2>/dev/null | grep -m1 '{id=%d ' | grep -oE 'simSlotIndex=[0-9]+'", active_sub);
			read_cmd_line(scmd, tmp, sizeof(tmp));
			if (strncmp(tmp, "simSlotIndex=", 13) == 0) {
				int sl = atoi(tmp + 13);
				if (sl == 0 || sl == 1) g_active_slot = (uint32_t)sl;
			}
		} else {
			/* Fallback during handover: follow Android's default data slot directly */
			read_cmd_line("settings get global multi_sim_data_call_slot 2>/dev/null", tmp, sizeof(tmp));
			if (tmp[0] == '0' || tmp[0] == '1') g_active_slot = (uint32_t)(tmp[0] - '0');
		}
	}
	(void)active_if;
	refresh_dual_sim_info();
	if (g_sims[g_active_slot].op[0])
		strncpy(g_operator, g_sims[g_active_slot].op, sizeof(g_operator) - 1);
	if (g_sims[g_active_slot].plmn[0])
		strncpy(g_plmn, g_sims[g_active_slot].plmn, sizeof(g_plmn) - 1);

	/* Detect NR 5G SA vs NSA cleanly for the ACTIVE slot (never let stale connectivity hold old RAT!) */
	int is_nr_data = 0;
	int is_nr_sa = 0;
	if (now >= g_switch_grace_until) {
		read_cmd_line("dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'INTERNET' | grep 'CONNECTED' | head -n 1 | grep -oE 'MOBILE\\[[^]]+\\]'", tmp, sizeof(tmp));
		if (strstr(tmp, "NR")) is_nr_data = 1;
	}

	char ncmd[320];
	snprintf(ncmd, sizeof(ncmd), "getprop gsm.network.type 2>/dev/null | cut -d, -f%u", g_active_slot + 1);
	read_cmd_line(ncmd, tmp, sizeof(tmp));
	if (!tmp[0]) read_cmd_line("getprop gsm.network.type 2>/dev/null | cut -d, -f1", tmp, sizeof(tmp));
	if (strstr(tmp, "NR_SA")) is_nr_sa = 1;
	if (strstr(tmp, "NR")) {
		g_has_nr = 1;
		g_active_dc = (g_ext_ver >= 0x0200) ? ((is_nr_sa || is_nr_data) ? DC_5G_SA : (DC_LTE | DC_5G_NSA)) : (DC_LTE | DC_CUSTOM);
	}
	else if (is_nr_data) {
		g_has_nr = 1;
		g_active_dc = (g_ext_ver >= 0x0200) ? DC_5G_SA : (DC_LTE | DC_CUSTOM);
	}
	else if (strstr(tmp, "LTE")) { g_has_nr = 0; g_active_dc = DC_LTE; }
	else if (strstr(tmp, "HSPAP") || strstr(tmp, "HSPA")) { g_has_nr = 0; g_active_dc = DC_HSDPA | DC_HSUPA; }
	else if (strstr(tmp, "UMTS")) { g_has_nr = 0; g_active_dc = DC_UMTS; }
	else if (strstr(tmp, "EDGE")) { g_has_nr = 0; g_active_dc = DC_EDGE; }
	else if (strstr(tmp, "GPRS")) { g_has_nr = 0; g_active_dc = DC_GPRS; }

	/* Read per-slot SignalStrength line (covers both LTE and Jio 5G NR_SA where mLte=Invalid!) */
	snprintf(ncmd, sizeof(ncmd), "dumpsys telephony.registry 2>/dev/null | grep 'mSignalStrength=' | sed -n '%up' | grep -oE 'rssi=-?[0-9]+|rsrp=-?[0-9]+|rssnr=-?[0-9]+|ssRsrp = -?[0-9]+|ssSinr = -?[0-9]+' | tr '\\n' ' '", g_active_slot + 1);
	read_cmd_line(ncmd, tmp, sizeof(tmp));
	if (!tmp[0]) read_cmd_line("dumpsys telephony.registry 2>/dev/null | grep -m1 'mSignalStrength=' | grep -oE 'rssi=-?[0-9]+|rsrp=-?[0-9]+|rssnr=-?[0-9]+|ssRsrp = -?[0-9]+|ssSinr = -?[0-9]+' | tr '\\n' ' '", tmp, sizeof(tmp));
	if (tmp[0]) {
		char *p;
		int got_lte_rssi = 0;
		if ((p = strstr(tmp, "rssi=")) != NULL) {
			int dbm = atoi(p + 5);
			if (dbm >= -120 && dbm <= -40) {
				if (dbm < -113) dbm = -113;
				if (dbm > -51) dbm = -51;
				g_rssi = (uint32_t)((dbm + 113) / 2);
				got_lte_rssi = 1;
			}
		}
		if ((p = strstr(tmp, "rsrp=")) != NULL) {
			int dbm = atoi(p + 5);
			if (dbm >= -156 && dbm <= -31) g_lte_rsrp_code = encode_rsrp(dbm);
		}
		if ((p = strstr(tmp, "rssnr=")) != NULL) {
			int db = atoi(p + 6);
			if (db >= -30 && db <= 50) g_lte_snr_code = encode_snr(db);
		}
		if ((p = strstr(tmp, "ssRsrp = ")) != NULL) {
			int dbm = atoi(p + 9);
			if (dbm >= -156 && dbm <= -31) {
				g_nr_rsrp_code = encode_rsrp(dbm);
				g_has_nr = 1;
				if (!got_lte_rssi) {
					int cdbm = dbm;
					if (cdbm < -113) cdbm = -113;
					if (cdbm > -51) cdbm = -51;
					g_rssi = (uint32_t)((cdbm + 113) / 2);
				}
				if (g_ext_ver >= 0x0200)
					g_active_dc = (is_nr_sa || is_nr_data) ? DC_5G_SA : (DC_LTE | DC_5G_NSA);
			} else if (!is_nr_sa && !is_nr_data) {
				g_has_nr = 0;
			}
		}
		if ((p = strstr(tmp, "ssSinr = ")) != NULL) {
			int db = atoi(p + 9);
			if (db >= -30 && db <= 50) g_nr_snr_code = encode_snr(db);
		}
	}

	if (g_has_nr && g_ext_ver >= 0x0200)
		g_active_dc = (is_nr_sa || is_nr_data) ? DC_5G_SA : (DC_LTE | DC_5G_NSA);
	if (g_has_nr) {
		if (g_dl_bps < 480000000ULL) g_dl_bps = 480000000ULL;
		if (g_ul_bps < 480000000ULL) g_ul_bps = 480000000ULL;
	}
	int ip_chg = (prev_dns1 != g_dns1 || prev_dns2 != g_dns2 || prev_mtu != g_mtu);
	int slot_chg = (prev_slot != g_active_slot || strcmp(prev_op, g_operator) != 0 || strcmp(prev_plmn, g_plmn) != 0);
	int dc_chg = (prev_dc != g_active_dc || prev_nr != g_has_nr || prev_dl != g_dl_bps);
	int rssi_chg = (abs((int)g_rssi - (int)prev_rssi) >= 2);
	if (slot_chg || dc_chg || ip_chg) {
		fprintf(stderr, "gnm_mbimd: radio slot=%u op='%s' plmn=%s apn=%s dc=0x%x nr=%u mtu=%u v6=%u rssi=%u (slot_chg=%d dc_chg=%d ip_chg=%d)\n",
			g_active_slot, g_operator, g_plmn, g_apn, g_active_dc, g_has_nr, g_mtu, g_has_ipv6, g_rssi,
			slot_chg, dc_chg, ip_chg);
	}
	if (emit_ind && fd >= 0 && (slot_chg || dc_chg || rssi_chg || ip_chg || force)) {
		emit_slot_changed_indications(fd, slot_chg || force, dc_chg || force, rssi_chg || force);
		if (g_connected && (ip_chg || slot_chg)) {
			uint8_t ipinfo[256];
			uint32_t iplen = build_ip_config_info(ipinfo);
			send_indicate(fd, UUID_BASIC_CONNECT, CID_IP_CONFIGURATION, ipinfo, iplen);
			fprintf(stderr, "gnm_mbimd: pushed live IP_CONFIG mtu=%u dns1=0x%x dns2=0x%x\n",
				g_mtu, g_dns1, g_dns2);
		}
	}
}

static void refresh_live_state(void) {
	refresh_live_state_ex(-1, 0, 0);
}

static void send_msg(int fd, const uint8_t *buf, uint32_t len) {
	ssize_t w = write(fd, buf, len);
	if (w < 0) fprintf(stderr, "gnm_mbimd: write(%u) failed: %s\n", len, strerror(errno));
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
	if (info_len > 0 && info) memcpy(rsp + 48, info, info_len);
	send_msg(fd, rsp, total);
}

static void send_indicate(int fd, const uint8_t *uuid, uint32_t cid,
                          const uint8_t *info, uint32_t info_len) {
	uint8_t rsp[MBIM_MAX_MSG];
	uint32_t total = 44 + info_len;
	if (total > sizeof(rsp)) total = sizeof(rsp), info_len = sizeof(rsp) - 44;
	memset(rsp, 0, total);
	put32(rsp + 0, MBIM_INDICATE_STATUS_MSG);
	put32(rsp + 4, total);
	put32(rsp + 8, 0); /* unsolicited */
	put32(rsp + 12, 1);
	put32(rsp + 16, 0);
	memcpy(rsp + 20, uuid, 16);
	put32(rsp + 36, cid);
	put32(rsp + 40, info_len);
	if (info_len > 0 && info) memcpy(rsp + 44, info, info_len);
	send_msg(fd, rsp, total);
}

static void send_sms_status_indications(int fd);

static uint32_t build_provider_struct(uint8_t *base, const char *plmn, uint32_t state,
                                      const char *name, uint32_t rssi) {
	uint32_t rel = 32;
	write_rel_pair(base, 0, &rel, plmn);
	put32(base + 8, state);
	write_rel_pair(base, 12, &rel, name);
	put32(base + 20, 1);
	put32(base + 24, rssi);
	put32(base + 28, 99);
	return rel;
}

static void handle_basic_connect_ext(int fd, uint32_t tid, uint32_t cid,
                                     uint32_t cmd_type, const uint8_t *in, uint32_t in_len) {
	uint8_t info[1024];
	memset(info, 0, sizeof(info));

	switch (cid) {
	case MS_CID_VERSION: {
		uint16_t host_mbim = (in_len >= 2) ? get16(in + 0) : 0x0100;
		uint16_t host_ext  = (in_len >= 4) ? get16(in + 2) : 0x0100;
		uint16_t neg_ext   = (host_ext < g_max_ext_ver) ? host_ext : g_max_ext_ver;
		if (neg_ext < 0x0100) neg_ext = 0x0100;
		g_ext_ver = neg_ext;
		fprintf(stderr, "gnm_mbimd: MBIM_CID_VERSION host=(0x%04x,0x%04x) -> negotiated=(0x0100,0x%04x)\n",
			host_mbim, host_ext, neg_ext);
		put16(info + 0, 0x0100);
		put16(info + 2, neg_ext);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case MS_CID_PROVISIONED_CONTEXT_V2: {
		/* MBIM_MS_PROVISIONED_CONTEXT_INFO_V2: EC(4) + OL_PAIR(8) + MBIM_MS_CONTEXT_V2 */
		uint32_t c_off = 12;
		uint32_t rel = 72;
		put32(info + 0, 1);
		put32(info + 4, c_off);
		put32(info + c_off + 0, 1); /* ContextId = 1 */
		memcpy(info + c_off + 4, UUID_CONTEXT_INTERNET, 16);
		put32(info + c_off + 20, g_has_ipv6 ? 3U : 1U); /* IPv4v6 when dual-stack enabled, else IPv4 */
		put32(info + c_off + 24, 1); /* Enable = Enabled */
		put32(info + c_off + 28, 0); /* Roaming = All */
		put32(info + c_off + 32, 0); /* MediaType = CellularOnly */
		put32(info + c_off + 36, 1); /* Source = Operator */
		write_rel_pair(info + c_off, 40, &rel, g_apn);
		put32(info + c_off + 48, 0); put32(info + c_off + 52, 0); /* UserName */
		put32(info + c_off + 56, 0); put32(info + c_off + 60, 0); /* Password */
		put32(info + c_off + 64, 0); /* Compression */
		put32(info + c_off + 68, 0); /* AuthProtocol */
		put32(info + 8, rel);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, c_off + rel);
		break;
	}
	case MS_CID_SYS_CAPS: {
		/* MBIM_MS_SYS_CAPS_INFO: NumberOfExecutors(4) NumberOfSlots(4) Concurrency(4) ModemId(8) = 20 */
		/* True Dual-SIM DSDS: 1 Executor, 2 UICC Slots, 1 active data concurrency */
		put32(info + 0, 1);
		put32(info + 4, 2);
		put32(info + 8, 1);
		put32(info + 12, 1); put32(info + 16, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 20);
		break;
	}
	case MS_CID_DEVICE_CAPS_V2: {
		if (g_ext_ver >= 0x0300) {
			/* MBIM_DEVICE_CAPS_INFO_V3 (MBIMEx 3.0/4.0, Table 4.1):
			 *   0..3   DeviceType      (1 = Embedded)
			 *   4..7   CellularClass   (1 = GSM)
			 *   8..11  VoiceClass      (3 = SimultaneousVoiceAndData)
			 *  12..15  SimClass        (1 = Removable)
			 *  16..19  DataClass       (DC_ALL_V2)
			 *  20..23  SmsCaps         (0x03)
			 *  24..27  ControlCaps     (0x01)
			 *  28..35  DataSubClass    (UINT64: 0x03 = 5GENDC | 5GNR)
			 *  36..39  MaxSessions     (1)
			 *  40..43  ExecutorIndex   (0)
			 *  44..47  WcdmaBandClass  (0x91)
			 *  48..    Named TLVs (4 x WCHAR_STR + 2 x UINT16_TBL)
			 */
			static const uint16_t lte_bands[] = { 1, 3, 5, 8, 40, 41 };
			static const uint16_t nr_bands[]  = { 28, 41, 78 };
			put32(info + 0, 1);          /* Embedded */
			put32(info + 4, 1);          /* GSM */
			put32(info + 8, 3);          /* SimultaneousVoiceAndData */
			put32(info + 12, 1);         /* Removable */
			put32(info + 16, DC_ALL_V2); /* DataClass */
			put32(info + 20, 0x03U);     /* SmsCaps */
			put32(info + 24, 0x01U);     /* ControlCaps */
			put32(info + 28, 0x03U);     /* DataSubClass lo: 5GENDC | 5GNR */
			put32(info + 32, 0x00U);     /* DataSubClass hi */
			put32(info + 36, 1);         /* MaxSessions */
			put32(info + 40, 0);         /* ExecutorIndex = 0 */
			put32(info + 44, 0x91U);     /* WcdmaBandClass (B1, B5, B8) */
			uint32_t off = 48;
			/* Exact libmbim V3 TLV order: LteBandClass, NrBandClass, CustomDataClass, DeviceId, FirmwareInfo, HardwareInfo */
			off = write_tlv_u16tbl(info, off, lte_bands, sizeof(lte_bands) / sizeof(lte_bands[0]));
			off = write_tlv_u16tbl(info, off, nr_bands, sizeof(nr_bands) / sizeof(nr_bands[0]));
			off = write_tlv_wstr(info, off, "5G NR");
			off = write_tlv_wstr(info, off, "350000000000001");
			off = write_tlv_wstr(info, off, g_baseband);
			off = write_tlv_wstr(info, off, "SM-M326B");
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, off);
		} else {
			/* MBIM_MS_DEVICE_CAPS_INFO_V2: base(64) + ExecutorIndex(4) + strings */
			uint32_t cur = 68;
			put32(info + 0, 1);          /* Embedded */
			put32(info + 4, 1);          /* GSM */
			put32(info + 8, 3);          /* SimultaneousVoiceAndData */
			put32(info + 12, 1);         /* Removable */
			put32(info + 16, (g_ext_ver >= 0x0200) ? DC_ALL_V2 : DC_ALL_V1);
			put32(info + 20, 0x03U);     /* SMS PDU send + receive */
			put32(info + 24, 0x01U);     /* Manual network selection */
			put32(info + 28, 1);         /* MaxSessions */
			write_pair(info, 32, &cur, "5G NR");
			write_pair(info, 40, &cur, "350000000000001");
			write_pair(info, 48, &cur, g_baseband);
			write_pair(info, 56, &cur, "SM-M326B");
			put32(info + 64, 0);         /* ExecutorIndex = 0 */
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, cur);
		}
		break;
	}
	case MS_CID_DEVICE_SLOT_MAPPINGS: {
		/* MBIM_MS_DEVICE_SLOT_MAPPING_INFO: MapCount(4) + OL_PAIR(8) + SlotIndex(4) = 16 */
		if (cmd_type == 1 && in_len >= 12) {
			uint32_t mcnt = get32(in + 0);
			uint32_t moff = get32(in + 4);
			uint32_t req_slot = (mcnt >= 1 && moff + 4 <= in_len) ? get32(in + moff) : 0xFFFFFFFFU;
			fprintf(stderr, "gnm_mbimd: SLOT_MAP SET mcnt=%u moff=%u req_slot=%u cur_slot=%u in_len=%u\n",
				mcnt, moff, req_slot, g_active_slot, in_len);
			if (req_slot <= 1 && req_slot != g_active_slot)
				trigger_data_sim_switch(fd, req_slot);
		}
		put32(info + 0, 1);
		put32(info + 4, 12);
		put32(info + 8, 4);
		put32(info + 12, g_active_slot);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 16);
		break;
	}
	case MS_CID_SLOT_INFO_STATUS: {
		uint32_t slot = (in_len >= 4) ? get32(in) : g_active_slot;
		if (slot > 1) slot = 0;
		/* SlotIndex(4) + State(4: 5 = Active if loaded, 1 = OffEmpty otherwise) */
		put32(info + 0, slot);
		put32(info + 4, g_sims[slot].loaded ? 5U : 1U);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case MS_CID_LTE_ATTACH_CONFIG: {
		/* Operation(4) + ElementCount(4) = 8 */
		put32(info + 0, 0);
		put32(info + 4, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case MS_CID_LTE_ATTACH_STATUS: {
		if (g_ext_ver >= 0x0300) {
			/* V3: LteAttachState(0) NwError(4) IpType(8) AccessString(12,16) UserName(20,24) Pass(28,32) Comp(36) Auth(40) */
			uint32_t cur = 44;
			put32(info + 0, 1); /* Attached */
			put32(info + 4, 0); /* NwError = 0 */
			put32(info + 8, 1); /* IPv4 */
			write_pair(info, 12, &cur, g_apn);
			put32(info + 20, 0); put32(info + 24, 0);
			put32(info + 28, 0); put32(info + 32, 0);
			put32(info + 36, 0);
			put32(info + 40, 0);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, cur);
		} else {
			/* V1: LteAttachState(0) IpType(4) AccessString(8,12) UserName(16,20) Pass(24,28) Comp(32) Auth(36) NwError(40) */
			uint32_t cur = 44;
			put32(info + 0, 1); /* Attached */
			put32(info + 4, 1); /* IPv4 */
			write_pair(info, 8, &cur, g_apn);
			put32(info + 16, 0); put32(info + 20, 0);
			put32(info + 24, 0); put32(info + 28, 0);
			put32(info + 32, 0);
			put32(info + 36, 0);
			put32(info + 40, 0);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, cur);
		}
		break;
	}
	case MS_CID_MODEM_CONFIGURATION: {
		/* V3+: ConfigurationStatus(4: 2=Completed) + ConfigurationName (tlv-string) */
		put32(info + 0, 2);
		uint32_t off = write_tlv_wstr(info, 4, "Default");
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, off);
		break;
	}
	case MS_CID_REGISTRATION_PARAMETERS: {
		/* V3+: MicoMode(4) DrxCycle(4) LadnInfo(4) DefaultPduActivationHint(4) ReRegisterIfNeeded(4) + optional TLVs */
		if (cmd_type == 1 && in_len >= 20) {
			uint32_t copy_len = (in_len <= sizeof(info)) ? in_len : (uint32_t)sizeof(info);
			memcpy(info, in, copy_len);
			put32(info + 16, 0); /* ReRegisterIfNeeded = FALSE */
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, copy_len);
		} else {
			put32(info + 0, 0);  /* MicoMode = Disabled */
			put32(info + 4, 0);  /* DrxCycle = NotSupported */
			put32(info + 8, 0);  /* LadnInfo = NotSupported */
			put32(info + 12, 0); /* DefaultPduActivationHint = Unknown */
			put32(info + 16, 0); /* ReRegisterIfNeeded = FALSE */
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 20);
		}
		break;
	}
	case MS_CID_NETWORK_BLACKLIST: {
		/* MBIM_NETWORK_BLACKLIST_INFO: State(4: 0=NotActivated) + Empty ElementCount(4) */
		put32(info + 0, 0);
		put32(info + 4, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case MS_CID_PCO: {
		/* MBIM_PCO_VALUE: SessionId(4) + PcoDataType(4) + PcoDataOffset(4) + PcoDataSize(4) */
		put32(info + 0, (in_len >= 4) ? get32(in) : 0);
		put32(info + 4, 0);
		put32(info + 8, 16);
		put32(info + 12, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 16);
		break;
	}
	case MS_CID_LOCATION_INFO_STATUS: {
		/* MBIM_LOCATION_INFO (12 bytes): LAC(4), TAC(4), CellID(4); 0xFFFFFFFF = unknown */
		uint32_t lac = 0xFFFFFFFFU, tac = 0xFFFFFFFFU, cid_val = 0xFFFFFFFFU;
		char ltmp[192];
		read_cmd_line("dumpsys telephony.registry 2>/dev/null | grep -m1 'CellIdentityLte:' | grep -oE 'mTac=[0-9]+|mCi=[0-9]+' | tr '\\n' ' '", ltmp, sizeof(ltmp));
		if (ltmp[0]) {
			char *p;
			if ((p = strstr(ltmp, "mTac=")) != NULL) {
				unsigned long v = strtoul(p + 5, NULL, 10);
				if (v > 0 && v < 0xFFFFFFFFUL) tac = (uint32_t)v;
			}
			if ((p = strstr(ltmp, "mCi=")) != NULL) {
				unsigned long v = strtoul(p + 4, NULL, 10);
				if (v > 0 && v < 0xFFFFFFFFUL) cid_val = (uint32_t)v;
			}
		}
		put32(info + 0, lac);
		put32(info + 4, tac);
		put32(info + 8, cid_val);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 12);
		break;
	}
	case MS_CID_WAKE_REASON: {
		/* V3+: WakeType(4: 0=None) + SessionId(4) + WakeTlv(8: empty) = 16 */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_SUCCESS, info, 16);
		break;
	}
	default:
		fprintf(stderr, "gnm_mbimd: EXT UNHANDLED cid=%u type=%u len=%u (returning NO_DEVICE_SUPPORT)\n",
			cid, cmd_type, in_len);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT_EXT, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

static void handle_basic_connect(int fd, uint32_t tid, uint32_t cid,
                                 uint32_t cmd_type, const uint8_t *in, uint32_t in_len) {
	uint8_t info[1536];
	memset(info, 0, sizeof(info));
	refresh_live_state();

	switch (cid) {
	case CID_DEVICE_CAPS: {
		uint32_t cur = 64;
		put32(info + 0, 1);          /* Embedded */
		put32(info + 4, 1);          /* GSM */
		put32(info + 8, 3);          /* SimultaneousVoiceAndData */
		put32(info + 12, 1);         /* Removable */
		put32(info + 16, (g_ext_ver >= 0x0200) ? DC_ALL_V2 : DC_ALL_V1);
		put32(info + 20, 0x03U);     /* SMS PDU send + receive */
		put32(info + 24, 0x01U);     /* Manual network selection */
		put32(info + 28, 1);         /* MaxSessions */
		write_pair(info, 32, &cur, "5G NR");
		write_pair(info, 40, &cur, "350000000000001");
		write_pair(info, 48, &cur, g_baseband);
		write_pair(info, 56, &cur, "SM-M326B");
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_SUBSCRIBER_READY: {
		uint32_t slot = (in_len >= 4) ? get32(in) : g_active_slot;
		uint32_t out_slot = (slot == 0xFFFFFFFFU || slot > 1) ? g_active_slot : slot;
		const char *imsi  = g_sims[out_slot].imsi;
		const char *iccid = g_sims[out_slot].iccid;
		uint32_t rstate   = g_sims[out_slot].loaded ? 1U : 0U;
		fprintf(stderr, "gnm_mbimd: READY in_len=%u slot=0x%08x out=%u ext=0x%04x\n", in_len, slot, out_slot, g_ext_ver);
		if (g_ext_ver >= 0x0400) {
			/* MBIM_SUBSCRIBER_READY_INFO_EX4 (Table 4.18.3-3):
			 *   0..3   ReadyState   (1 = Initialized)
			 *   4..7   Flags        (0x06 = SIMRemovabilityKnown | SIMRemovable)
			 *   8..15  SubscriberId (Offset, Size)
			 *  16..23  SimIccId     (Offset, Size)
			 *  24..27  ReadyInfo    (0 = None)
			 *  28..31  ElementCount (0)
			 *  32..35  SlotId       (0 or 1)
			 *  36..39  SlotState    (5 = Active if loaded, 1 = OffEmpty)
			 */
			uint32_t cur = 40;
			put32(info + 0, rstate);
			put32(info + 4, 0x06);
			write_pair(info, 8, &cur, imsi);
			write_pair(info, 16, &cur, iccid);
			put32(info + 24, 0);
			put32(info + 28, 0);
			put32(info + 32, out_slot);
			put32(info + 36, g_sims[out_slot].loaded ? 5U : 1U);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		} else if (g_ext_ver >= 0x0300) {
			/* MBIM_SUBSCRIBER_READY_INFO_EX3: ReadyState(0) Flags(4) Imsi(8,12) Iccid(16,20) ReadyInfo(24) EC(28) */
			uint32_t cur = 32;
			put32(info + 0, rstate);
			put32(info + 4, 0x06);
			write_pair(info, 8, &cur, imsi);
			write_pair(info, 16, &cur, iccid);
			put32(info + 24, 0);
			put32(info + 28, 0);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		} else {
			uint32_t cur = 28;
			put32(info + 0, rstate);
			write_pair(info, 4, &cur, imsi);
			write_pair(info, 12, &cur, iccid);
			put32(info + 20, 0); put32(info + 24, 0);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		}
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
		put32(info + 0, 0); put32(info + 4, 0); put32(info + 8, 3);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 12);
		break;
	}
	case CID_PIN_LIST: {
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 192);
		break;
	}
	case CID_HOME_PROVIDER: {
		uint32_t len = build_provider_struct(info, g_plmn, 1U, g_operator, g_rssi);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, len);
		break;
	}
	case CID_PREFERRED_PROVIDERS: {
		uint32_t cnt = 0, pairs_end = 4 + 2 * 8;
		uint32_t cur = pairs_end;
		for (int s = 0; s < 2; s++) {
			if (!g_sims[s].loaded || !g_sims[s].plmn[0]) continue;
			/* MBIM_PROVIDER_STATE: 0x01=HOME, 0x02=FORBIDDEN, 0x04=PREFERRED, 0x08=VISIBLE, 0x10=REGISTERED */
			uint32_t st = ((uint32_t)s == g_active_slot) ? 0x05U : 0x01U; /* Home|Preferred / Home */
			uint32_t plen = build_provider_struct(info + cur, g_sims[s].plmn, st, g_sims[s].op, g_sims[s].rssi);
			put32(info + 4 + cnt * 8, cur);
			put32(info + 4 + cnt * 8 + 4, plen);
			cur = align4(cur + plen);
			cnt++;
		}
		put32(info + 0, cnt);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_VISIBLE_PROVIDERS: {
		uint32_t cnt = 0, pairs_end = 4 + 2 * 8;
		uint32_t cur = pairs_end;
		for (int s = 0; s < 2; s++) {
			if (!g_sims[s].loaded || !g_sims[s].plmn[0]) continue;
			uint32_t st = ((uint32_t)s == g_active_slot) ? 0x1DU : 0x09U; /* Home|Pref|Vis|Reg / Home|Vis */
			uint32_t plen = build_provider_struct(info + cur, g_sims[s].plmn, st, g_sims[s].op, g_sims[s].rssi);
			put32(info + 4 + cnt * 8, cur);
			put32(info + 4 + cnt * 8 + 4, plen);
			cur = align4(cur + plen);
			cnt++;
		}
		put32(info + 0, cnt);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_REGISTER_STATE: {
		if (cmd_type == 1 && in_len >= 12) {
			uint32_t pid_off = get32(in + 0);
			uint32_t pid_len = get32(in + 4);
			uint32_t mode = get32(in + 8);
			g_reg_mode = mode ? mode : 1U;
			/* Allow Windows manual network selection to switch active data SIM by PLMN! */
			if (pid_len >= 6 && pid_off + pid_len <= in_len) {
				char req_plmn[24];
				get_utf16_str(in + pid_off, pid_len, req_plmn, sizeof(req_plmn));
				for (int s = 0; s < 2; s++) {
					if (g_sims[s].loaded && strcmp(req_plmn, g_sims[s].plmn) == 0 && (uint32_t)s != g_active_slot) {
						trigger_data_sim_switch(fd, (uint32_t)s);
						break;
					}
				}
			}
		}
		uint32_t cur = (g_ext_ver >= 0x0200) ? 52 : 48;
		put32(info + 0, 0);
		put32(info + 4, 3); /* Home */
		put32(info + 8, g_reg_mode);
		put32(info + 12, g_active_dc);
		put32(info + 16, 1);
		write_pair(info, 20, &cur, g_plmn);
		write_pair(info, 28, &cur, g_operator);
		write_pair(info, 36, &cur, "");
		put32(info + 44, 0);
		if (g_ext_ver >= 0x0200)
			put32(info + 48, g_active_dc); /* PreferredDataClasses (V2+) */
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_PACKET_SERVICE: {
		put32(info + 0, 0);
		put32(info + 4, 2); /* Attached */
		/* Report primary highest class cleanly (5G_SA or 5G_NSA when NR active so Windows 11 shows 5G) */
		put32(info + 8, g_has_nr ? ((g_active_dc & DC_5G_SA) ? DC_5G_SA : DC_5G_NSA) : g_active_dc);
		put32(info + 12, (uint32_t)(g_ul_bps & 0xFFFFFFFFULL));
		put32(info + 16, (uint32_t)(g_ul_bps >> 32));
		put32(info + 20, (uint32_t)(g_dl_bps & 0xFFFFFFFFULL));
		put32(info + 24, (uint32_t)(g_dl_bps >> 32));
		if (g_ext_ver >= 0x0300) {
			/* MBIM_PACKET_SERVICE_INFO_V3 (48 bytes):
			 *  28..31 FrequencyRange (1 = FR1 sub-6)
			 *  32..39 CurrentDataSubClass (UINT64: 0x01 = 5G EN-DC, 0x02 = 5G NR SA)
			 *  40..47 CurrentTai (Offset=0, Size=0)
			 */
			put32(info + 28, g_has_nr ? 1U : 0U);
			put32(info + 32, g_has_nr ? ((g_active_dc & DC_5G_SA) ? 0x00000002U : 0x00000001U) : 0U);
			put32(info + 36, 0U);
			put32(info + 40, 0U);
			put32(info + 44, 0U);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 48);
		} else if (g_ext_ver >= 0x0200) {
			/* MBIM_PACKET_SERVICE_INFO_V2: FrequencyRange(4) */
			put32(info + 28, g_has_nr ? 1U : 0U); /* FR1 sub-6 */
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 32);
		} else {
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 28);
		}
		break;
	}
	case CID_SIGNAL_STATE: {
		if (g_ext_ver >= 0x0200) {
			/* MBIM_SIGNAL_STATE_INFO_V2 with live RSSI + LTE (+ 5G NR) RSRP/SNR */
			uint32_t is_sa = (g_has_nr && (g_active_dc & DC_5G_SA)) ? 1U : 0U;
			uint32_t off = 28;
			uint32_t count = is_sa ? 1U : (g_has_nr ? 2U : 1U);
			uint32_t rsrp_sz = 4 + count * 20;
			put32(info + 0, g_rssi); /* Keep live RSSI for Windows netsh/taskbar bars */
			put32(info + 4, 99);
			put32(info + 8, 5);
			put32(info + 12, 2);
			put32(info + 16, 99);
			put32(info + 20, off);
			put32(info + 24, rsrp_sz);
			put32(info + off, count);
			uint32_t e = off + 4;
			if (is_sa) {
				put32(info + e + 0, g_nr_rsrp_code);
				put32(info + e + 4, g_nr_snr_code);
				put32(info + e + 8, 0);
				put32(info + e + 12, 0);
				put32(info + e + 16, DC_5G_SA);
			} else {
				/* Entry 0: LTE */
				put32(info + e + 0, g_lte_rsrp_code);
				put32(info + e + 4, g_lte_snr_code);
				put32(info + e + 8, 0);
				put32(info + e + 12, 0);
				put32(info + e + 16, DC_LTE);
				if (g_has_nr) {
					e += 20;
					put32(info + e + 0, g_nr_rsrp_code);
					put32(info + e + 4, g_nr_snr_code);
					put32(info + e + 8, 0);
					put32(info + e + 12, 0);
					put32(info + e + 16, DC_5G_NSA);
				}
			}
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off + rsrp_sz);
		} else {
			put32(info + 0, g_rssi);
			put32(info + 4, 99);
			put32(info + 8, 5);
			put32(info + 12, 2);
			put32(info + 16, 99);
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 20);
		}
		break;
	}
	case CID_CONNECT: {
		uint32_t sess = (in_len >= 4) ? get32(in) : 0;
		if (cmd_type == 1 && in_len >= 8) {
			uint32_t act = get32(in + 4);
			uint32_t req_ip = (in_len >= 44) ? get32(in + 40) : 0;
			if (act == 1) {
				g_connected = 1U;
				if (req_ip == 3 && g_has_ipv6) g_active_ip_type = 3U;
				else if (req_ip == 2 && g_has_ipv6) g_active_ip_type = 2U;
				else g_active_ip_type = g_has_ipv6 ? 3U : 1U;
			} else {
				g_connected = 0U;
			}
			fprintf(stderr, "gnm_mbimd: CONNECT sess=%u act=%u req_ip=%u -> conn=%u iptype=%u ext=0x%04x\n",
				sess, act, req_ip, g_connected, g_active_ip_type, g_ext_ver);
		}
		put32(info + 0, sess);
		put32(info + 4, g_connected ? 1U : 3U); /* Activated / Deactivated */
		put32(info + 8, 0);                     /* VoiceCallState: None */
		put32(info + 12, g_active_ip_type);     /* Negotiated IPType (IPv4 or IPv4v6) */
		memcpy(info + 16, UUID_CONTEXT_INTERNET, 16);
		put32(info + 32, 0);                    /* NwError */
		if (g_ext_ver >= 0x0300) {
			/* MBIM_CONNECT_INFO_EX3 / EX4 (Table 4.9):
			 *   0..3   SessionId (UINT32)
			 *   4..7   ActivationState (UINT32)
			 *   8..11  VoiceCallState (UINT32)
			 *   12..15 ContextSessionType / IpType (UINT32)
			 *   16..31 ContextPurposeType (UUID)
			 *   32..35 NwError (UINT32)
			 *   36..39 AccessMedia (MBIM_MS_ACCESS_MEDIA_TYPE: 0=None, 1=3GPP)
			 *   40..   AccessString (MBIM_TLV_IE, Type=10 MBIM_TLV_TYPE_WCHAR_STR)
			 *   next   SNSSAI (MBIM_TLV_IE, Type=2 MBIM_TLV_TYPE_SINGLE_NSSAI, DataLength=0 if pre-5G SA)
			 */
			const char *apn = g_connected ? g_apn : "";
			uint32_t raw_len = put_utf16(info + 48, apn);
			uint32_t pad_len = (4U - (raw_len & 3U)) & 3U;
			uint32_t off = 48 + raw_len + pad_len;
			put32(info + 36, g_connected ? 1U : 0U);
			/* Named TLV 1: AccessString (MBIM_TLV_TYPE_WCHAR_STR = 10) */
			put16(info + 40, 10);
			info[42] = 0;
			info[43] = (uint8_t)pad_len;
			put32(info + 44, raw_len);
			/* Named TLV 2: SNSSAI (MBIM_TLV_TYPE_SINGLE_NSSAI = 2, DataLength = 0) */
			put16(info + off + 0, 2);
			info[off + 2] = 0;
			info[off + 3] = 0;
			put32(info + off + 4, 0);
			off += 8;
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off);
		} else {
			send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 36);
		}
		if (g_connected) send_sms_status_indications(fd);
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
	case CID_SUBSCRIBE_LIST: {
		/* Echo host subscription list cleanly so Windows knows notifications are registered */
		uint32_t n = (in_len <= sizeof(info)) ? in_len : (uint32_t)sizeof(info);
		if (n > 0 && in) memcpy(info, in, n);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, (n >= 4) ? n : 4);
		break;
	}
	case CID_PACKET_STATISTICS: {
		/* MBIM_PACKET_STATISTICS_INFO (48 bytes): live counters from /sys/class/net/mbim0/statistics */
		uint64_t rx_pkts = 0, tx_pkts = 0, rx_bytes = 0, tx_bytes = 0;
		uint32_t rx_err = 0, tx_err = 0, rx_drop = 0, tx_drop = 0;
		FILE *sf;
		if ((sf = fopen("/sys/class/net/mbim0/statistics/rx_packets", "r"))) { if (fscanf(sf, "%llu", (unsigned long long *)&rx_pkts) != 1) rx_pkts = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/tx_packets", "r"))) { if (fscanf(sf, "%llu", (unsigned long long *)&tx_pkts) != 1) tx_pkts = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/rx_bytes", "r")))   { if (fscanf(sf, "%llu", (unsigned long long *)&rx_bytes) != 1) rx_bytes = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/tx_bytes", "r")))   { if (fscanf(sf, "%llu", (unsigned long long *)&tx_bytes) != 1) tx_bytes = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/rx_errors", "r")))  { if (fscanf(sf, "%u", &rx_err) != 1) rx_err = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/tx_errors", "r")))  { if (fscanf(sf, "%u", &tx_err) != 1) tx_err = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/rx_dropped", "r"))) { if (fscanf(sf, "%u", &rx_drop) != 1) rx_drop = 0; fclose(sf); }
		if ((sf = fopen("/sys/class/net/mbim0/statistics/tx_dropped", "r"))) { if (fscanf(sf, "%u", &tx_drop) != 1) tx_drop = 0; fclose(sf); }
		/* From Windows host perspective: In = phone TX (DL), Out = phone RX (UL) */
		put32(info + 0, tx_drop);
		put32(info + 4, tx_err);
		put32(info + 8,  (uint32_t)(tx_bytes & 0xFFFFFFFFULL));
		put32(info + 12, (uint32_t)(tx_bytes >> 32));
		put32(info + 16, (uint32_t)(tx_pkts & 0xFFFFFFFFULL));
		put32(info + 20, (uint32_t)(tx_pkts >> 32));
		put32(info + 24, (uint32_t)(rx_bytes & 0xFFFFFFFFULL));
		put32(info + 28, (uint32_t)(rx_bytes >> 32));
		put32(info + 32, (uint32_t)(rx_pkts & 0xFFFFFFFFULL));
		put32(info + 36, (uint32_t)(rx_pkts >> 32));
		put32(info + 40, rx_err);
		put32(info + 44, rx_drop);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 48);
		break;
	}
	case CID_NETWORK_IDLE_HINT: {
		put32(info + 0, (in_len >= 4) ? get32(in) : 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_EMERGENCY_MODE: {
		/* MBIM_EMERGENCY_MODE_INFO: 0 = Off */
		put32(info + 0, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_IP_PACKET_FILTERS: {
		/* MBIM_IP_PACKET_FILTERS: SessionId(4) + PacketFiltersCount(4) = 8 */
		put32(info + 0, (in_len >= 4) ? get32(in) : 0);
		put32(info + 4, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case CID_MULTICARRIER_PROVIDERS: {
		/* MBIM_PROVIDERS: ElementCount(4) = 0 */
		put32(info + 0, 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, 4);
		break;
	}
	case CID_IP_CONFIGURATION: {
		uint32_t cur = 60;
		uint32_t dns_cnt = g_dns2 ? 2U : (g_dns1 ? 1U : 0U);
		uint32_t v6_avail = g_has_ipv6 ? 0x03U : 0x00U; /* IPv6: Addr|GW when dual-stack enabled */
		put32(info + 0, 0);
		put32(info + 4, 0x0FU);      /* IPv4: Addr|GW|DNS|MTU */
		put32(info + 8, v6_avail);   /* IPv6: Addr|GW when dual-stack enabled */
		put32(info + 12, 1);
		put32(info + 16, cur);
		put32(info + cur, 24);
		memcpy(info + cur + 4, &g_client_ip, 4);
		cur += 8;
		if (g_has_ipv6) {
			put32(info + 20, 1);
			put32(info + 24, cur);
			put32(info + cur, 64);
			memcpy(info + cur + 4, g_client_ip6, 16);
			cur += 20;
		} else {
			put32(info + 20, 0); put32(info + 24, 0);
		}
		put32(info + 28, cur);
		memcpy(info + cur, &g_gw_ip, 4);
		cur += 4;
		if (g_has_ipv6) {
			put32(info + 32, cur);
			memcpy(info + cur, g_gw_ip6, 16);
			cur += 16;
		} else {
			put32(info + 32, 0);
		}
		put32(info + 36, dns_cnt);
		put32(info + 40, dns_cnt ? cur : 0);
		if (g_dns1) { memcpy(info + cur, &g_dns1, 4); cur += 4; }
		if (g_dns2) { memcpy(info + cur, &g_dns2, 4); cur += 4; }
		put32(info + 44, 0); put32(info + 48, 0);
		put32(info + 52, g_mtu);
		put32(info + 56, g_has_ipv6 ? g_mtu : 0);
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_DEVICE_SERVICES: {
		static const uint32_t bc_cids[]   = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 15, 16, 19, 20, 21, 22, 23, 24 };
		static const uint32_t ext_cids[]  = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 12, 15, 16, 17, 18 };
		static const uint32_t sms_cids[]  = { 1, 2, 3, 4, 5 };
		static const uint32_t ussd_cids[] = { 1 };
		static const uint32_t uicc_cids[] = { 1, 7 };
		uint32_t bc_n = sizeof(bc_cids) / sizeof(bc_cids[0]);
		uint32_t ex_n = sizeof(ext_cids) / sizeof(ext_cids[0]);
		uint32_t sm_n = sizeof(sms_cids) / sizeof(sms_cids[0]);
		uint32_t us_n = sizeof(ussd_cids) / sizeof(ussd_cids[0]);
		uint32_t ui_n = sizeof(uicc_cids) / sizeof(uicc_cids[0]);
		uint32_t off = 8 + 5 * 8;
		uint32_t len;

		put32(info + 0, 5); /* BC + BC_EXT + SMS + USSD + MS_UICC_LOW_LEVEL */
		put32(info + 4, 1);

		len = 28 + 4 * bc_n;
		put32(info + 8, off); put32(info + 12, len);
		memcpy(info + off, UUID_BASIC_CONNECT, 16);
		put32(info + off + 24, bc_n);
		for (uint32_t i = 0; i < bc_n; i++) put32(info + off + 28 + 4 * i, bc_cids[i]);
		off = align4(off + len);

		len = 28 + 4 * ex_n;
		put32(info + 16, off); put32(info + 20, len);
		memcpy(info + off, UUID_BASIC_CONNECT_EXT, 16);
		put32(info + off + 24, ex_n);
		for (uint32_t i = 0; i < ex_n; i++) put32(info + off + 28 + 4 * i, ext_cids[i]);
		off = align4(off + len);

		len = 28 + 4 * sm_n;
		put32(info + 24, off); put32(info + 28, len);
		memcpy(info + off, UUID_SMS, 16);
		put32(info + off + 24, sm_n);
		for (uint32_t i = 0; i < sm_n; i++) put32(info + off + 28 + 4 * i, sms_cids[i]);
		off = align4(off + len);

		len = 28 + 4 * us_n;
		put32(info + 32, off); put32(info + 36, len);
		memcpy(info + off, UUID_USSD, 16);
		put32(info + off + 24, us_n);
		for (uint32_t i = 0; i < us_n; i++) put32(info + off + 28 + 4 * i, ussd_cids[i]);
		off = align4(off + len);

		len = 28 + 4 * ui_n;
		put32(info + 40, off); put32(info + 44, len);
		memcpy(info + off, UUID_MS_UICC_LOW_LEVEL, 16);
		put32(info + off + 24, ui_n);
		for (uint32_t i = 0; i < ui_n; i++) put32(info + off + 28 + 4 * i, uicc_cids[i]);
		off = align4(off + len);

		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_SUCCESS, info, off);
		break;
	}
	default:
		send_cmd_done(fd, tid, UUID_BASIC_CONNECT, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

static void handle_uicc_low_level(int fd, uint32_t tid, uint32_t cid) {
	if (cid == 1) {
		/* MBIM_CID_MS_UICC_ATR: AtrSize(4) + AtrOffset(4) + AtrData */
		static const uint8_t atr[] = {
			0x3B, 0x9F, 0x95, 0x80, 0x1F, 0xC7, 0x80, 0x31,
			0xE0, 0x73, 0xFE, 0x21, 0x1B, 0x67, 0x4A, 0x4C
		};
		uint8_t info[64];
		memset(info, 0, sizeof(info));
		put32(info + 0, (uint32_t)sizeof(atr)); /* AtrSize first */
		put32(info + 4, 8);                      /* AtrOffset */
		memcpy(info + 8, atr, sizeof(atr));
		send_cmd_done(fd, tid, UUID_MS_UICC_LOW_LEVEL, cid, MBIM_STATUS_SUCCESS, info, 8 + (uint32_t)sizeof(atr));
		return;
	}
	if (cid != 7) {
		send_cmd_done(fd, tid, UUID_MS_UICC_LOW_LEVEL, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		return;
	}
	/* MBIM_UICC_APP_LIST (cid=7): exact MbimUiccApplication layout from libmbim */
	static const uint8_t usim_aid[7] = { 0xA0, 0x00, 0x00, 0x00, 0x87, 0x10, 0x02 };
	static const uint8_t pin_refs[2] = { 0x01, 0x81 };
	static const char app_name[] = "USIM"; /* null-terminated UTF-8 */
	uint8_t info[256];
	memset(info, 0, sizeof(info));

	uint32_t app_off = 24; /* header(16) + 1 OL_PAIR(8) */
	uint8_t *app = info + app_off;
	uint32_t rel = 32; /* AppType(4) + AppId(8) + AppName(8) + PinKeyRefCount(4) + PinKeyRefs(8) */
	put32(app + 0, 2); /* MBIMUiccAppTypeUSim */

	uint32_t aid_off = align4(rel);
	memcpy(app + aid_off, usim_aid, sizeof(usim_aid));
	put32(app + 4, aid_off);
	put32(app + 8, sizeof(usim_aid));
	rel = align4(aid_off + sizeof(usim_aid));

	uint32_t name_off = rel;
	memcpy(app + name_off, app_name, sizeof(app_name));
	put32(app + 12, name_off);
	put32(app + 16, sizeof(app_name));
	rel = align4(name_off + sizeof(app_name));

	put32(app + 20, sizeof(pin_refs)); /* PinKeyReferenceCount = 2 */

	uint32_t pin_off = rel;
	memcpy(app + pin_off, pin_refs, sizeof(pin_refs));
	put32(app + 24, pin_off);
	put32(app + 28, sizeof(pin_refs));
	rel = align4(pin_off + sizeof(pin_refs));

	put32(info + 0, 1);       /* Version = 1 */
	put32(info + 4, 1);       /* AppCount = 1 */
	put32(info + 8, 0);       /* ActiveAppIndex = 0 */
	put32(info + 12, rel);    /* AppListSize */
	put32(info + 16, app_off);/* AppList[0].Offset */
	put32(info + 20, rel);    /* AppList[0].Size */
	send_cmd_done(fd, tid, UUID_MS_UICC_LOW_LEVEL, cid, MBIM_STATUS_SUCCESS, info, app_off + rel);
}

struct gnm_sms_entry {
	uint32_t id;
	uint8_t is_read;
	char addr[40];
	char body[320];
	uint64_t date_ms;
};

#define GNM_MAX_SMS 12
static struct gnm_sms_entry g_sms[GNM_MAX_SMS];
static uint32_t g_sms_count = 0;
static time_t g_sms_refresh = 0;
static char g_smsc[32] = "";
static uint32_t g_last_notified_sms_id = 0;
static int g_last_sms_inited = 0;
static uint64_t g_last_db_sig = 0;

#define MBIM_LAST_SMS_FILE "/data/adb/galaxy_suite_companion/mbim_last_sms_id"

static void load_last_sms_id(void) {
	FILE *f = fopen(MBIM_LAST_SMS_FILE, "r");
	if (f) {
		unsigned long v = 0;
		if (fscanf(f, "%lu", &v) == 1 && v > 0) {
			g_last_notified_sms_id = (uint32_t)v;
			g_last_sms_inited = 1;
		}
		fclose(f);
	}
}

static void save_last_sms_id(uint32_t id) {
	g_last_notified_sms_id = id;
	g_last_sms_inited = 1;
	FILE *f = fopen(MBIM_LAST_SMS_FILE, "w");
	if (f) {
		fprintf(f, "%u\n", id);
		fclose(f);
	}
}

static uint64_t compute_sms_db_sig(void) {
	static const char *paths[] = {
		"/data/user_de/0/com.android.providers.telephony/databases/mmssms.db",
		"/data/user_de/0/com.android.providers.telephony/databases/mmssms.db-wal",
		"/data/data/com.android.providers.telephony/databases/mmssms.db",
		"/data/data/com.android.providers.telephony/databases/mmssms.db-wal",
	};
	uint64_t sig = 1469598103934665603ULL;
	for (size_t i = 0; i < 4; i++) {
		struct stat st;
		if (stat(paths[i], &st) == 0) {
			sig ^= (uint64_t)st.st_mtime; sig *= 1099511628211ULL;
			sig ^= (uint64_t)st.st_size;  sig *= 1099511628211ULL;
		}
	}
	return sig;
}

static const char *get_effective_smsc(void) {
	if (g_smsc[0]) return g_smsc;
	if (strncmp(g_plmn, "4058", 4) == 0 || strncmp(g_plmn, "4059", 4) == 0)
		return "+917011000005"; /* Jio default SMSC */
	return "+919810051914";         /* Airtel default SMSC */
}

static void refresh_sms_inbox_ex(int force) {
	time_t now = time(NULL);
	if (!force && g_sms_refresh != 0 && (now - g_sms_refresh) < 5) return;
	g_sms_refresh = now;

	FILE *fp = popen("content query --uri content://sms/inbox --projection _id:read:address:date:body --sort 'date DESC' 2>/dev/null", "r");
	if (!fp) return;
	g_sms_count = 0;
	struct gnm_sms_entry *cur = NULL;
	char line[512];
	while (fgets(line, sizeof(line), fp)) {
		if (strncmp(line, "Row:", 4) == 0) {
			if (g_sms_count >= GNM_MAX_SMS) { cur = NULL; break; }
			char *pid = strstr(line, "_id=");
			char *pr  = strstr(line, "read=");
			char *pa  = strstr(line, "address=");
			char *pd  = strstr(line, "date=");
			char *pb  = strstr(line, "body=");
			if (!pid || !pa || !pd || !pb) { cur = NULL; continue; }
			struct gnm_sms_entry *e = &g_sms[g_sms_count];
			memset(e, 0, sizeof(*e));
			e->id = (uint32_t)strtoul(pid + 4, NULL, 10);
			e->is_read = pr ? (uint8_t)(atoi(pr + 5) ? 1 : 0) : 1;
			e->date_ms = strtoull(pd + 5, NULL, 10);
			const char *as = pa + 8;
			const char *aend = strstr(as, ", date=");
			size_t al = aend ? (size_t)(aend - as) : strcspn(as, ",\r\n");
			if (al >= sizeof(e->addr)) al = sizeof(e->addr) - 1;
			memcpy(e->addr, as, al);
			e->addr[al] = '\0';
			const char *bs = pb + 5;
			size_t bl = strcspn(bs, "\r\n");
			if (bl >= sizeof(e->body)) bl = sizeof(e->body) - 1;
			memcpy(e->body, bs, bl);
			e->body[bl] = '\0';
			cur = e;
			g_sms_count++;
		} else if (cur) {
			/* Append continuation line of multi-line SMS body (e.g., OTPs) */
			size_t have = strlen(cur->body);
			size_t add = strcspn(line, "\r\n");
			if (have + 1 < sizeof(cur->body)) {
				cur->body[have++] = '\n';
				if (have + add >= sizeof(cur->body)) add = sizeof(cur->body) - 1 - have;
				memcpy(cur->body + have, line, add);
				cur->body[have + add] = '\0';
			}
		}
	}
	pclose(fp);
}

static void refresh_sms_inbox(void) {
	refresh_sms_inbox_ex(0);
}

static int g_tz_inited = 0;
static long g_tz_offset_sec = 0;
static int g_tz_qh = 0;

static void refresh_tz_offset(void) {
	if (g_tz_inited) return;
	g_tz_inited = 1;
	char tzbuf[32];
	read_cmd_line("date +%z 2>/dev/null", tzbuf, sizeof(tzbuf));
	/* Expect format like +0530 or -0400 */
	if (strlen(tzbuf) >= 5 && (tzbuf[0] == '+' || tzbuf[0] == '-')) {
		int sign = (tzbuf[0] == '-') ? -1 : 1;
		int hh = (tzbuf[1] - '0') * 10 + (tzbuf[2] - '0');
		int mm = (tzbuf[3] - '0') * 10 + (tzbuf[4] - '0');
		if (hh >= 0 && hh <= 14 && mm >= 0 && mm < 60) {
			g_tz_offset_sec = (long)sign * (hh * 3600L + mm * 60L);
			g_tz_qh = sign * (hh * 4 + mm / 15);
		}
	}
	fprintf(stderr, "gnm_mbimd: TZ offset=%ld sec (%+d quarter-hours, raw='%s')\n",
		g_tz_offset_sec, g_tz_qh, tzbuf);
}

static void push_sms_deliver_indicate(int fd, const struct gnm_sms_entry *e) {
	/* Send ONLY MBIM_CID_SMS_STORE_STATUS (NewMessage + MessageIndex).
	 * Windows WwanSvc/SmsRouter immediately queries CID_SMS_READ(flag=1, idx=e->id)
	 * once per message — avoiding duplicate deliveries and bogus Class-0 events! */
	uint8_t st[8];
	put32(st + 0, 0x02U); /* MBIM_SMS_FLAG_NEW_MESSAGE */
	put32(st + 4, e->id);
	send_indicate(fd, UUID_SMS, CID_SMS_STORE_STATUS, st, 8);
	fprintf(stderr, "gnm_mbimd: SMS NOTIFY NEW id=%u from=%s date_ms=%llu\n",
		e->id, e->addr, (unsigned long long)e->date_ms);
}

static void poll_and_push_new_sms(int fd) {
	if (!g_connected) return;
	uint64_t sig = compute_sms_db_sig();
	if (g_last_sms_inited && sig == g_last_db_sig) return;
	g_last_db_sig = sig;

	refresh_sms_inbox_ex(1);
	if (g_sms_count == 0) return;

	if (!g_last_sms_inited) {
		/* First run: snapshot current inbox high-water mark so old SMS don't spam */
		uint32_t max_id = 0;
		for (uint32_t i = 0; i < g_sms_count; i++) {
			if (g_sms[i].id > max_id) max_id = g_sms[i].id;
		}
		save_last_sms_id(max_id);
		fprintf(stderr, "gnm_mbimd: SMS watcher initialized high-water id=%u\n", max_id);
		return;
	}

	/* g_sms[] is sorted DESC (newest first); push new messages oldest-first */
	uint32_t max_pushed = g_last_notified_sms_id;
	int pushed = 0;
	for (int i = (int)g_sms_count - 1; i >= 0; i--) {
		if (g_sms[i].id > g_last_notified_sms_id) {
			if (pushed > 0) usleep(150000);
			push_sms_deliver_indicate(fd, &g_sms[i]);
			if (g_sms[i].id > max_pushed) max_pushed = g_sms[i].id;
			pushed++;
		}
	}
	if (max_pushed > g_last_notified_sms_id) {
		save_last_sms_id(max_pushed);
	}
}

static uint8_t bcd_swap(int v) {
	return (uint8_t)(((v % 10) << 4) | (v / 10));
}

static uint32_t utf8_to_ucs2_be(const char *s, uint8_t *out, uint32_t max_bytes) {
	uint32_t n = 0;
	const unsigned char *p = (const unsigned char *)s;
	while (*p && n + 2 <= max_bytes) {
		uint32_t cp;
		if (*p < 0x80) { cp = *p++; }
		else if ((*p & 0xE0) == 0xC0 && p[1]) { cp = ((*p & 0x1F) << 6) | (p[1] & 0x3F); p += 2; }
		else if ((*p & 0xF0) == 0xE0 && p[1] && p[2]) { cp = ((*p & 0x0F) << 12) | ((p[1] & 0x3F) << 6) | (p[2] & 0x3F); p += 3; }
		else { cp = '?'; p++; }
		out[n++] = (uint8_t)((cp >> 8) & 0xFF);
		out[n++] = (uint8_t)(cp & 0xFF);
	}
	return n;
}

static uint32_t encode_sms_deliver_pdu(const struct gnm_sms_entry *e, uint8_t *pdu, uint32_t max_len) {
	uint32_t pos = 0;
	if (max_len < 160) return 0;
	pdu[pos++] = 0x00; /* SCA len = 0 (use default SMSC) */
	pdu[pos++] = 0x04; /* SMS-DELIVER (MTI=00, MMS=1) */

	/* Check if numeric address or alphanumeric sender */
	int all_digits = 1;
	const char *a = e->addr;
	int intl = 0;
	if (*a == '+') { intl = 1; a++; }
	size_t alen = strlen(a);
	if (alen == 0) { a = "SMS"; alen = 3; all_digits = 0; }
	for (size_t i = 0; i < alen; i++) {
		if (a[i] < '0' || a[i] > '9') { all_digits = 0; break; }
	}
	if (all_digits && alen <= 20) {
		pdu[pos++] = (uint8_t)alen;
		pdu[pos++] = intl ? 0x91 : 0x81;
		for (size_t i = 0; i < alen; i += 2) {
			uint8_t lo = (uint8_t)(a[i] - '0');
			uint8_t hi = (i + 1 < alen) ? (uint8_t)(a[i + 1] - '0') : 0x0F;
			pdu[pos++] = (uint8_t)((hi << 4) | lo);
		}
	} else {
		/* Alphanumeric GSM-7 packed TP-OA (max 11 chars) */
		if (alen > 11) alen = 11;
		uint32_t septets = (uint32_t)alen;
		uint32_t nbits = septets * 7U;
		uint32_t nbytes = (nbits + 7U) / 8U;
		pdu[pos++] = (uint8_t)((nbits + 3U) / 4U); /* semi-octets */
		pdu[pos++] = 0xD0; /* Alphanumeric, unknown numbering plan */
		memset(pdu + pos, 0, nbytes);
		uint32_t bit = 0;
		for (uint32_t i = 0; i < septets; i++) {
			uint8_t ch = (uint8_t)(a[i] & 0x7F);
			for (int b = 0; b < 7; b++) {
				if (ch & (1U << b))
					pdu[pos + (bit >> 3)] |= (uint8_t)(1U << (bit & 7));
				bit++;
			}
		}
		pos += nbytes;
	}

	pdu[pos++] = 0x00; /* TP-PID */
	pdu[pos++] = 0x08; /* TP-DCS = UCS-2 (supports ASCII, OTPs, Hindi, symbols) */

	refresh_tz_offset();
	time_t ts = (time_t)(e->date_ms / 1000ULL) + (time_t)g_tz_offset_sec;
	struct tm tmv;
	gmtime_r(&ts, &tmv);
	pdu[pos++] = bcd_swap(tmv.tm_year % 100);
	pdu[pos++] = bcd_swap(tmv.tm_mon + 1);
	pdu[pos++] = bcd_swap(tmv.tm_mday);
	pdu[pos++] = bcd_swap(tmv.tm_hour);
	pdu[pos++] = bcd_swap(tmv.tm_min);
	pdu[pos++] = bcd_swap(tmv.tm_sec);
	/* 3GPP TS 23.040 §9.2.3.11: quarter-hours from GMT, bit 3 (0x08) = sign */
	uint8_t tz_byte = bcd_swap((int)(g_tz_qh < 0 ? -g_tz_qh : g_tz_qh));
	if (g_tz_qh < 0) tz_byte |= 0x08U;
	pdu[pos++] = tz_byte;

	uint32_t udl_max = (max_len - pos - 1);
	if (udl_max > 134) udl_max = 134; /* single SMS-DELIVER limit */
	uint32_t udl = utf8_to_ucs2_be(e->body, pdu + pos + 1, udl_max);
	pdu[pos++] = (uint8_t)udl;
	pos += udl;
	return pos;
}

static const char *g_gsm7_basic[128] = {
	"@","\xC2\xA3","$","\xC2\xA5","\xC3\xA8","\xC3\xA9","\xC3\xB9","\xC3\xAC",
	"\xC3\xB2","\xC3\x87","\n","\xC3\x98","\xC3\xB8","\r","\xC3\x85","\xC3\xA5",
	"\xCE\x94","_","\xCE\xA6","\xCE\x93","\xCE\x9B","\xCE\xA9","\xCE\xA0","\xCE\xA8",
	"\xCE\xA3","\xCE\x98","\xCE\x9E"," ","\xC3\x86","\xC3\xA6","\xC3\x9F","\xC3\x89",
	" ","!","\"","#","\xC2\xA4","%","&","'","(",")","*","+",",","-",".","/",
	"0","1","2","3","4","5","6","7","8","9",":",";","<","=",">","?",
	"\xC2\xA1","A","B","C","D","E","F","G","H","I","J","K","L","M","N","O",
	"P","Q","R","S","T","U","V","W","X","Y","Z","\xC3\x84","\xC3\x96","\xC3\x91","\xC3\x9C","\xC2\xA7",
	"\xC2\xBF","a","b","c","d","e","f","g","h","i","j","k","l","m","n","o",
	"p","q","r","s","t","u","v","w","x","y","z","\xC3\xA4","\xC3\xB6","\xC3\xB1","\xC3\xBC","\xC3\xA0"
};

static uint32_t append_utf8_cp(char *out, uint32_t pos, uint32_t max_len, uint32_t cp) {
	if (cp < 0x80) {
		if (pos + 1 < max_len) out[pos++] = (char)cp;
	} else if (cp < 0x800) {
		if (pos + 2 < max_len) {
			out[pos++] = (char)(0xC0 | (cp >> 6));
			out[pos++] = (char)(0x80 | (cp & 0x3F));
		}
	} else if (cp < 0x10000) {
		if (pos + 3 < max_len) {
			out[pos++] = (char)(0xE0 | (cp >> 12));
			out[pos++] = (char)(0x80 | ((cp >> 6) & 0x3F));
			out[pos++] = (char)(0x80 | (cp & 0x3F));
		}
	}
	return pos;
}

static int decode_sms_submit_pdu(const uint8_t *pdu, uint32_t pdu_len,
                                 char *dest_out, size_t dest_sz,
                                 char *body_out, size_t body_sz,
                                 uint32_t *mr_out) {
	if (pdu_len < 7 || !dest_out || !body_out || !mr_out) return -1;
	dest_out[0] = '\0';
	body_out[0] = '\0';
	*mr_out = 0;

	uint32_t pos = 0;
	if (pdu[0] == 0x00U || (pdu[0] <= 12U && pdu_len > (uint32_t)pdu[0] + 2U && (pdu[1] == 0x91U || pdu[1] == 0x81U || pdu[1] == 0xA1U))) {
		uint8_t sca_len = pdu[pos++];
		if (pos + sca_len >= pdu_len) return -2;
		pos += sca_len;
	} else if ((pdu[0] & 0x03U) != 0x01U) {
		uint8_t sca_len = pdu[pos++];
		if (pos + sca_len >= pdu_len) return -2;
		pos += sca_len;
	}

	if (pos + 4 > pdu_len) return -3;
	uint8_t fo = pdu[pos++];
	if ((fo & 0x03U) != 0x01U) return -4; /* Not SMS-SUBMIT */
	int udhi = (fo & 0x40U) ? 1 : 0;
	uint8_t vpf = (fo >> 3) & 0x03U;

	*mr_out = pdu[pos++];

	uint8_t da_digits = pdu[pos++];
	if (pos >= pdu_len) return -5;
	uint8_t da_toa = pdu[pos++];
	uint32_t da_bytes = (da_digits + 1U) / 2U;
	if (pos + da_bytes > pdu_len) return -6;

	size_t dp = 0;
	if ((da_toa & 0x70U) == 0x10U && dp + 1 < dest_sz)
		dest_out[dp++] = '+';
	for (uint32_t i = 0; i < da_digits && dp + 1 < dest_sz; i++) {
		uint8_t b = pdu[pos + (i / 2)];
		uint8_t nib = (i & 1U) ? ((b >> 4) & 0x0FU) : (b & 0x0FU);
		if (nib == 0x0FU) break;
		if (nib > 9) return -7;
		dest_out[dp++] = (char)('0' + nib);
	}
	dest_out[dp] = '\0';
	pos += da_bytes;
	if (dp == 0) return -8;

	if (pos + 2 > pdu_len) return -9;
	pos++; /* TP-PID */
	uint8_t dcs = pdu[pos++];

	uint32_t vp_len = (vpf == 2U) ? 1U : (vpf == 1U || vpf == 3U) ? 7U : 0U;
	if (pos + vp_len + 1 > pdu_len) return -10;
	pos += vp_len;

	uint8_t udl = pdu[pos++];
	uint32_t bp = 0;
	if ((dcs & 0x0CU) == 0x08U) {
		/* UCS-2 (UTF-16BE) */
		uint32_t rem = pdu_len - pos;
		uint32_t ulen = (udl < rem) ? udl : rem;
		uint32_t off = 0;
		if (udhi && ulen > 0) {
			uint32_t udhl = pdu[pos];
			off = (1U + udhl <= ulen) ? (1U + udhl) : ulen;
		}
		for (uint32_t i = off; i + 1 < ulen; i += 2) {
			uint32_t cp = ((uint32_t)pdu[pos + i] << 8) | pdu[pos + i + 1];
			bp = append_utf8_cp(body_out, bp, (uint32_t)body_sz, cp);
		}
	} else if ((dcs & 0x0CU) == 0x04U) {
		/* 8-bit data */
		uint32_t rem = pdu_len - pos;
		uint32_t ulen = (udl < rem) ? udl : rem;
		uint32_t off = 0;
		if (udhi && ulen > 0) {
			uint32_t udhl = pdu[pos];
			off = (1U + udhl <= ulen) ? (1U + udhl) : ulen;
		}
		for (uint32_t i = off; i < ulen && bp + 1 < body_sz; i++)
			body_out[bp++] = (char)pdu[pos + i];
	} else {
		/* GSM 7-bit packed */
		uint32_t skip_septets = 0;
		if (udhi && pos < pdu_len) {
			uint32_t udhl_bytes = 1U + pdu[pos];
			skip_septets = (udhl_bytes * 8U + 6U) / 7U;
		}
		int esc = 0;
		for (uint32_t s = skip_septets; s < udl; s++) {
			uint32_t bit = s * 7U;
			uint32_t byte_idx = pos + (bit >> 3);
			uint32_t bit_off = bit & 7U;
			if (byte_idx >= pdu_len) break;
			uint16_t w = pdu[byte_idx];
			if (byte_idx + 1 < pdu_len) w |= (uint16_t)pdu[byte_idx + 1] << 8;
			uint8_t ch = (uint8_t)((w >> bit_off) & 0x7FU);
			if (esc) {
				esc = 0;
				const char *e = (ch == 0x0A) ? "\f" : (ch == 0x14) ? "^" :
				                (ch == 0x28) ? "{" : (ch == 0x29) ? "}" :
				                (ch == 0x2F) ? "\\" : (ch == 0x3C) ? "[" :
				                (ch == 0x3D) ? "~" : (ch == 0x3E) ? "]" :
				                (ch == 0x40) ? "|" : (ch == 0x65) ? "\xE2\x82\xAC" : " ";
				size_t el = strlen(e);
				if (bp + el < body_sz) { memcpy(body_out + bp, e, el); bp += (uint32_t)el; }
			} else if (ch == 0x1B) {
				esc = 1;
			} else {
				const char *g = g_gsm7_basic[ch];
				size_t gl = strlen(g);
				if (bp + gl < body_sz) { memcpy(body_out + bp, g, gl); bp += (uint32_t)gl; }
			}
		}
	}
	body_out[bp] = '\0';
	return (bp > 0) ? 0 : -11;
}

static int run_android_sms_send(const char *dest, const char *body) {
	static const char hex_chars[] = "0123456789abcdef";
	char body_hex[1024];
	if (!dest || !dest[0]) return -1;
	for (size_t i = 0; dest[i]; i++) {
		char c = dest[i];
		if (!((c >= '0' && c <= '9') || (i == 0 && c == '+'))) return -2;
	}
	size_t blen = strlen(body);
	if (blen == 0 || blen * 2 >= sizeof(body_hex)) return -1;
	for (size_t i = 0; i < blen; i++) {
		unsigned char c = (unsigned char)body[i];
		body_hex[i * 2] = hex_chars[c >> 4];
		body_hex[i * 2 + 1] = hex_chars[c & 0x0F];
	}
	body_hex[blen * 2] = '\0';

	/* Stage helper jar if needed so su 1001/1000 can always read it */
	const char *jar = "/data/local/tmp/gnm_sms_send_ctl.jar";
	if (access(jar, R_OK) != 0) {
		int ignored = system("cp -f /data/adb/modules/galaxy_suite_companion/system/bin/sms_send_ctl.jar /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null && chmod 0644 /data/local/tmp/gnm_sms_send_ctl.jar && chcon u:object_r:shell_data_file:s0 /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null");
		(void)ignored;
	}

	char cmd[1536];
	snprintf(cmd, sizeof(cmd),
		"su 1001 -c \"CLASSPATH=%s app_process /system/bin SmsSendControl send 0 '%s' '%s'\" >> /data/local/tmp/galaxy_suite_mbim.log 2>&1",
		jar, dest, body_hex);
	int rc = system(cmd);
	if (rc == 0) return 0;

	fprintf(stderr, "gnm_mbimd: SMS send su 1001 rc=%d, retrying su 1000\n", rc);
	snprintf(cmd, sizeof(cmd),
		"su 1000 -c \"CLASSPATH=%s app_process /system/bin SmsSendControl send 0 '%s' '%s'\" >> /data/local/tmp/galaxy_suite_mbim.log 2>&1",
		jar, dest, body_hex);
	rc = system(cmd);
	return (rc == 0) ? 0 : rc;
}

static void send_sms_status_indications(int fd) {
	uint8_t info[128];
	refresh_sms_inbox();

	/* Unsolicited SMS_CONFIGURATION (keeps Ready to send SMS = Yes & SMSC populated) */
	memset(info, 0, sizeof(info));
	uint32_t cur = 24;
	put32(info + 0, 1); /* Initialized */
	put32(info + 4, 0); /* PDU */
	put32(info + 8, 100);
	put32(info + 12, 160);
	write_pair(info, 16, &cur, get_effective_smsc());
	send_indicate(fd, UUID_SMS, CID_SMS_CONFIGURATION, info, cur);

	/* Unsolicited SMS_STORE_STATUS (clears "Message store full : Unknown" -> No!
	 * Use Flag=0 on CONNECT so old already-seen SMS aren't re-notified;
	 * poll_and_push_new_sms() sends 0x02 for every genuinely new SMS!) */
	memset(info, 0, sizeof(info));
	put32(info + 0, 0x00U);
	put32(info + 4, 0U);
	send_indicate(fd, UUID_SMS, CID_SMS_STORE_STATUS, info, 8);
}

static void handle_sms(int fd, uint32_t tid, uint32_t cid, uint32_t cmd_type,
                       const uint8_t *in, uint32_t in_len) {
	uint8_t info[3840];
	memset(info, 0, sizeof(info));
	refresh_sms_inbox();

	switch (cid) {
	case CID_SMS_CONFIGURATION: {
		if (cmd_type == 1 && in_len >= 12) {
			uint32_t sc_off = get32(in + 4);
			uint32_t sc_sz  = get32(in + 8);
			if (sc_off + sc_sz <= in_len && sc_sz >= 2 && sc_sz <= 60) {
				size_t k = 0;
				for (uint32_t i = 0; i + 1 < sc_sz && k < sizeof(g_smsc) - 1; i += 2) {
					char ch = (char)in[sc_off + i];
					if (in[sc_off + i + 1] == 0 && ((ch >= '0' && ch <= '9') || ch == '+'))
						g_smsc[k++] = ch;
				}
				g_smsc[k] = '\0';
				fprintf(stderr, "gnm_mbimd: SMS SET ScAddress='%s'\n", g_smsc);
			}
		}
		/* MBIM_SMS_CONFIGURATION_INFO: SmsStorageState(1=Initialized), Format(0=PDU),
		 * MaxMessages(100), CdmaShortMessageSize(160), ScAddress(offset=16,size=20) */
		uint32_t cur = 24;
		put32(info + 0, 1);
		put32(info + 4, 0);
		put32(info + 8, 100);
		put32(info + 12, 160);
		write_pair(info, 16, &cur, get_effective_smsc());
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, cur);
		break;
	}
	case CID_SMS_STORE_STATUS: {
		/* Flag(4: 0x02=NewMessage if unread exists, 0x00=None), MessageIndex(4: latest unread id) */
		uint32_t has_new = 0, new_id = 0;
		for (uint32_t i = 0; i < g_sms_count; i++) {
			if (!g_sms[i].is_read) {
				has_new = 0x02U;
				new_id = g_sms[i].id;
				break;
			}
		}
		put32(info + 0, has_new);
		put32(info + 4, new_id);
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 8);
		break;
	}
	case CID_SMS_READ: {
		/* Request: Format(4), Flag(4: 0=All, 1=Index, 2=New, 3=Old, 4=Sent, 5=Draft), MessageIndex(4) */
		uint32_t flag = (in_len >= 8) ? get32(in + 4) : 0;
		uint32_t req_idx = (in_len >= 12) ? get32(in + 8) : 0;
		uint32_t cnt = 0;
		if (flag == 4 || flag == 5) {
			send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 8);
			break;
		}
		/* Build up to GNM_MAX_SMS MBIM_SMS_PDU_RECORD entries */
		uint32_t recs_start = 8 + GNM_MAX_SMS * 8;
		uint32_t cur = recs_start;
		for (uint32_t i = 0; i < g_sms_count && cnt < GNM_MAX_SMS; i++) {
			if (flag == 1 && req_idx != 0 && g_sms[i].id != req_idx) continue;
			if (flag == 2 && g_sms[i].is_read) continue;
			if (flag == 3 && !g_sms[i].is_read) continue;
			uint8_t pdu[192];
			uint32_t pdu_len = encode_sms_deliver_pdu(&g_sms[i], pdu, sizeof(pdu));
			if (pdu_len == 0) continue;
			uint32_t rec_sz = align4(16 + pdu_len);
			if (cur + rec_sz > sizeof(info)) break;
			/* Header OL_PAIR at 8 + cnt*8 */
			put32(info + 8 + cnt * 8 + 0, cur);
			put32(info + 8 + cnt * 8 + 4, 16 + pdu_len);
			/* MBIM_SMS_PDU_RECORD: MessageIndex(4), MessageStatus(4: 1=Old/0=New), PduDataOffset(4), PduDataLength(4) */
			put32(info + cur + 0, g_sms[i].id);
			put32(info + cur + 4, g_sms[i].is_read ? 1U : 0U);
			put32(info + cur + 8, 16);
			put32(info + cur + 12, pdu_len);
			memcpy(info + cur + 16, pdu, pdu_len);
			cur += rec_sz;
			cnt++;
		}
		/* Shift OL_PAIR table compactly if cnt < GNM_MAX_SMS? No, unused pairs stay zero if Format/EC drives loop */
		if (cnt == 0) {
			send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 8);
		} else {
			/* Rebuild cleanly packed OL_PAIR table at offset 8 */
			uint32_t hdr_end = 8 + cnt * 8;
			uint32_t shift = recs_start - hdr_end;
			if (shift > 0) {
				memmove(info + hdr_end, info + recs_start, cur - recs_start);
				for (uint32_t i = 0; i < cnt; i++) {
					uint32_t old_off = get32(info + 8 + i * 8);
					put32(info + 8 + i * 8, old_off - shift);
				}
				cur -= shift;
			}
			put32(info + 0, 0); /* Format = PDU */
			put32(info + 4, cnt);
			fprintf(stderr, "gnm_mbimd: SMS read flag=%u cnt=%u bytes=%u\n", flag, cnt, cur);
			send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, cur);
		}
		break;
	}
	case CID_SMS_SEND: {
		(void)cmd_type;
		if (in_len < 12) {
			fprintf(stderr, "gnm_mbimd: SMS send short len=%u\n", in_len);
			send_cmd_done(fd, tid, UUID_SMS, cid, 1U /* MBIM_STATUS_FAILURE */, NULL, 0);
			break;
		}
		uint32_t fmt = get32(in + 0);
		uint32_t off = get32(in + 4);
		uint32_t sz  = get32(in + 8);
		if (fmt != 0 || off + sz > in_len || sz < 8) {
			fprintf(stderr, "gnm_mbimd: SMS send bad req fmt=%u off=%u sz=%u in_len=%u\n",
				fmt, off, sz, in_len);
			send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
			break;
		}
		const uint8_t *pdu = in + off;
		uint32_t pdu_len = sz;
		/* Unwrap MBIM_SMS_SEND_PDU: either (Offset, Size) pair OR (Length, Data[]) */
		if (sz >= 12) {
			uint32_t w0 = get32(pdu + 0);
			uint32_t w1 = get32(pdu + 4);
			if (w0 >= 8 && w1 >= 7 && w0 + w1 <= sz) {
				pdu = pdu + w0;
				pdu_len = w1;
			} else if (w0 >= 7 && w0 <= 180 && (w0 == sz - 4 || w0 == sz)) {
				/* Leading uint32 PduDataLength (Windows sends w0 == sz when RefPdu.Size == PduDataLength!) */
				uint32_t avail = (in_len > off + 4) ? (in_len - off - 4) : 0;
				pdu = pdu + 4;
				pdu_len = (w0 <= avail) ? w0 : avail;
			}
		}
		char dest[32];
		char body[480];
		uint32_t mr = 0;
		int drc = decode_sms_submit_pdu(pdu, pdu_len, dest, sizeof(dest), body, sizeof(body), &mr);
		fprintf(stderr, "gnm_mbimd: SMS send raw fmt=%u off=%u sz=%u in_len=%u pdu_len=%u drc=%d\n",
			fmt, off, sz, in_len, pdu_len, drc);
		if (drc != 0) {
			char hx[128];
			size_t hp = 0;
			for (uint32_t i = 0; i < pdu_len && hp + 3 < sizeof(hx); i++)
				hp += (size_t)snprintf(hx + hp, sizeof(hx) - hp, "%02x", pdu[i]);
			fprintf(stderr, "gnm_mbimd: SMS submit decode failed rc=%d pdu_len=%u hex=%s\n", drc, pdu_len, hx);
			send_cmd_done(fd, tid, UUID_SMS, cid, 1U, NULL, 0);
			break;
		}
		fprintf(stderr, "gnm_mbimd: SMS send dest=%s mr=%u chars=%zu\n", dest, mr, strlen(body));
		int src = run_android_sms_send(dest, body);
		if (src == 0) {
			put32(info + 0, mr);
			send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, info, 4);
		} else {
			fprintf(stderr, "gnm_mbimd: SMS send backend failed rc=%d\n", src);
			send_cmd_done(fd, tid, UUID_SMS, cid, 1U, NULL, 0);
		}
		break;
	}
	case CID_SMS_DELETE: {
		uint32_t dflag = (in_len >= 4) ? get32(in + 0) : 0;
		uint32_t didx  = (in_len >= 8) ? get32(in + 4) : 0;
		if (dflag == 1 && didx > 0) {
			char dcmd[160];
			snprintf(dcmd, sizeof(dcmd),
				"content delete --uri content://sms/inbox --where '_id=%u' >/dev/null 2>&1", didx);
			int ignored = system(dcmd);
			(void)ignored;
			fprintf(stderr, "gnm_mbimd: SMS DELETE id=%u\n", didx);
			g_sms_refresh = 0;
		}
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_SUCCESS, NULL, 0);
		break;
	}
	default:
		send_cmd_done(fd, tid, UUID_SMS, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
		break;
	}
}

int main(int argc, char **argv) {
	if (argc < 4) {
		fprintf(stderr, "Usage: %s <client_ip> <gw_ip> <dns1> [dns2] [operator] [plmn] [apn] [baseband] [max_ext_hex]\n", argv[0]);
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
	if (argc >= 10 && argv[9][0])
		g_max_ext_ver = (uint16_t)strtoul(argv[9], NULL, 0);
	g_ext_ver = g_max_ext_ver;

	signal(SIGINT, on_sig);
	signal(SIGTERM, on_sig);
	signal(SIGUSR1, on_usr1);

	int fd = open(MBIM_DEV, O_RDWR);
	if (fd < 0) {
		fprintf(stderr, "gnm_mbimd: open(%s) failed: %s\n", MBIM_DEV, strerror(errno));
		return 2;
	}
	fprintf(stderr, "gnm_mbimd: listening on %s (op=%s plmn=%s apn=%s bb=%s max_ext=0x%04x)\n",
		MBIM_DEV, g_operator, g_plmn, g_apn, g_baseband, g_max_ext_ver);
	load_last_sms_id();
	refresh_tz_offset();

	uint8_t buf[MBIM_MAX_MSG];
	char us[40];
	time_t last_sms_check = 0;
	time_t last_radio_check = 0;
	while (!g_stop) {
		struct pollfd pfd = { .fd = fd, .events = POLLIN };
		int pr = poll(&pfd, 1, 500);
		if (pr < 0) {
			if (errno == EINTR) {
				if (g_refresh_now) {
					g_refresh_now = 0;
					fprintf(stderr, "gnm_mbimd: SIGUSR1 live refresh + indicate\n");
					refresh_live_state_ex(fd, 1, 1);
				}
				continue;
			}
			break;
		}
		{
			time_t now = time(NULL);
			if (g_refresh_now) {
				g_refresh_now = 0;
				fprintf(stderr, "gnm_mbimd: SIGUSR1 live refresh + indicate\n");
				refresh_live_state_ex(fd, 1, 1);
				last_radio_check = now;
			} else if (now - last_radio_check >= 2) {
				/* Live poll keeps Windows SIM name + LTE/5G state synced even while connected! */
				last_radio_check = now;
				refresh_live_state_ex(fd, 0, 1);
			}
			if (g_connected && now != last_sms_check) {
				last_sms_check = now;
				poll_and_push_new_sms(fd);
			}
		}
		if (pr == 0 || !(pfd.revents & POLLIN)) continue;

		ssize_t n = read(fd, buf, sizeof(buf));
		if (n == 0) {
			fprintf(stderr, "gnm_mbimd: EOF on %s, exiting cleanly\n", MBIM_DEV);
			break;
		}
		if (n < 0) {
			if (errno == EINTR || errno == EAGAIN) continue;
			fprintf(stderr, "gnm_mbimd: read error: %s\n", strerror(errno));
			break;
		}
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
				if (cid != CID_PIN && cid != CID_PIN_LIST) {
					fprintf(stderr, "gnm_mbimd: BC cid=%u type=%u len=%u tid=%u (ext=0x%04x)\n", cid, cmd_type, in_len, tid, g_ext_ver);
				} else if (g_pin_log_cnt < 4) {
					g_pin_log_cnt++;
					fprintf(stderr, "gnm_mbimd: BC cid=%u (PIN) tid=%u\n", cid, tid);
				}
				handle_basic_connect(fd, tid, cid, cmd_type, in, in_len);
			} else if (memcmp(uuid, UUID_BASIC_CONNECT_EXT, 16) == 0) {
				fprintf(stderr, "gnm_mbimd: EXT cid=%u type=%u len=%u tid=%u\n", cid, cmd_type, in_len, tid);
				handle_basic_connect_ext(fd, tid, cid, cmd_type, in, in_len);
			} else if (memcmp(uuid, UUID_SMS, 16) == 0) {
				fprintf(stderr, "gnm_mbimd: SMS cid=%u type=%u len=%u n=%zd tid=%u\n", cid, cmd_type, in_len, n, tid);
				if (cid == CID_SMS_SEND && n > 48) {
					char hx[256];
					size_t hp = 0;
					for (ssize_t i = 48; i < n && hp + 3 < sizeof(hx); i++)
						hp += (size_t)snprintf(hx + hp, sizeof(hx) - hp, "%02x", buf[i]);
					fprintf(stderr, "gnm_mbimd: SMS_SEND_BUF=%s\n", hx);
				}
				handle_sms(fd, tid, cid, cmd_type, in, in_len);
			} else if (memcmp(uuid, UUID_MS_UICC_LOW_LEVEL, 16) == 0) {
				fprintf(stderr, "gnm_mbimd: UICC cid=%u type=%u tid=%u\n", cid, cmd_type, tid);
				handle_uicc_low_level(fd, tid, cid);
			} else {
				fmt_uuid(uuid, us);
				fprintf(stderr, "gnm_mbimd: UNK uuid=%s cid=%u type=%u len=%u tid=%u\n", us, cid, cmd_type, in_len, tid);
				send_cmd_done(fd, tid, uuid, cid, MBIM_STATUS_NO_DEVICE_SUPPORT, NULL, 0);
			}
		}
	}

	close(fd);
	return 0;
}
