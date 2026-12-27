# GalaxyNetMaster & Galaxy Master Suite Companion

Dedicated repository for the **GalaxyNetMaster** Android app (`com.galaxynetmaster`) and its paired **Galaxy Master Suite Companion** Magisk module (`galaxy_suite_companion`) targeting the **Samsung Galaxy M32 5G (`SM-M326B` / `a32x`, MT6853 Dimensity 720, Android 13 One UI 5.1)**.

## Repository Layout

| Path | Description |
|---|---|
| `GalaxyNetMaster/` | Android Kotlin / Jetpack Compose app (`versionName=1.34`, `versionCode=35`, bundled companion `v1.43`). |
| `magisk_galaxy_suite/` | Companion Magisk module source (`version=v1.43`, `versionCode=44`), `service.sh` guardian, stealth & AQM engine, static `tc`/`ip7`/`ethtool`/`busybox`/`lan_discovery_relay`. |
| `pc_scripts/` | Windows PowerShell scripts with UAC self-elevation: `Apply-LowLatency-PC.ps1` and `Restore-Default-PC.ps1`. |
| `docs/` | `M326B_BRIDGED_LAN_IMPLEMENTATION_PLAN.md` (USB RNDIS ↔ SoftAP bridging investigation). |
| `release/` | Gitignored local release artifacts (`GalaxyNetMaster-debug-companion-v1.43.apk`, `galaxy_suite_companion_v1.43.zip`). |

## Highlights in `v1.43`

- **Packet Optimizer & AQM:** Override-safe `fq_codel` (`target 3ms interval 40ms`) & CAKE support across dynamic `rmnet*`/`v4-rmnet*`/`rndis0`/`swlan0` interfaces, full live `tc` qdisc/classifier/action allowlists, and persistent USB RNDIS batching (`dl=4, ul=4, gso=1, tx_wakeup_threshold=4, qmult=64`).
- **Low-Jitter Transport Tuning:** `tcp_limit_output_bytes=262144` aligned across `service.sh` and `TetherBoostManager.kt`, `tcp_rmem`/`tcp_wmem` low-bloat defaults, `printk 4 4 1 7`, `dpt:53` reconcile guard, and boot release of stuck `2.0 GHz` PPM CPU min-freq floor (`keep_cpu_min_lock` opt-out).
- **16-Vector Stealth Mode (`stealth.conf`):** Toggleable TTL/HL + `tc` BPF guard, MSS clamp, DUN bypass, DNS redirect (**default OFF / ISP DNS**), IPv4-Only tether, IPv6 NAT66, 10-signature OS/captive-portal probe shield, LAN discovery leak guard, DoT (`:853`), TCP timestamps sanitizer (OFF by default for BBR), BPF offload toggle, DoH (`:443`), Hotspot IPv6 RA block (type 134), QUIC/HTTP3 (`UDP :443`), ICMP time-exceeded shield, DSCP normalization, and honest VPN/DPI reality-check card — every card displays **Cons / Risk, Packet Loss, Jitter / Latency, and Bandwidth** impacts.

## Build & Verify

```powershell
# Unit tests & Debug APK (JDK 17 + Gradle 8.13)
cd GalaxyNetMaster
./gradlew testDebugUnitTest assembleDebug
```
