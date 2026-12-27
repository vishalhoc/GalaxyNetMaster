# SM-M326B kernel/app compatibility

## Live validation snapshot

Checked against the USB-ADB-connected SM-M326B running kernel build #6 on 2026-11-12:

- Device: SM-M326B (`RZCR904AE4Z`), Android 13 / API 33, kernel `4.14.186-27095505 #6`, Magisk root context.
- Live network defaults in the latest read-only check: TCP congestion control `bbr`, default qdisc `fq_codel`, ZRAM compressor `zstd`.
- Dynamic fsync is currently `1`. In this kernel's `vfs_fsync_range` implementation, that path returns success without issuing the requested sync; this is a data-durability risk, not a safe general-purpose speed switch.
- Android tethering reports `mIsBpfEnabled: true`, but its dump also contains downstream offload errors. The service flag is not proof that every tether downstream or flow is offloaded successfully.
- The earlier 2026-11-11 snapshot reported companion module v1.29 installed but not reboot-activated. Verify the current installed module version and boot activation separately; this app update does not claim the new companion service is active until installed and rebooted.
- USB mass-storage/configfs support is built and Samsung vendor init defines `bicr,adb`. APK installation briefly left Android's USB service reporting MTP; RNDIS was restored through `svc usb setFunctions rndis` and verified (`current_functions=RNDIS`, `sys.usb.config/state=rndis,adb`, `rndis0=192.168.66.20/24`). No BICR mode was activated. The free loop device is distinct from loop0; live loop0 backs `/system/apex/com.android.i18n.apex`.

## Kernel capabilities surfaced in the app

`Kernel Features` separates build support from live values and user-space tooling. A compiled driver alone does not prove that the required binary, peripheral, permission, Android service, or working hardware path exists.

| Capability | App presentation / usable path | Current limitation |
| --- | --- | --- |
| FQ, FQ-CoDel, CAKE, HTB, TBF, PIE, MQPRIO, MULTIQ, NETEM, RED, GRED, SFQ, HHF | Packet & QoS exposes live-supported qdiscs in the advanced per-interface editor; bounded presets remain for FQ-CoDel, HTB, and TBF | Running kernel config and `tc` parser are checked independently. `mq` roots are protected from root replacement; NETEM is test-only and never persisted. A qdisc does not guarantee low loss or gaming priority. |
| Flower, FW, matchall, cgroup, BPF classifiers; skbedit, gact, pedit, csum, nat, BPF, mirred, police actions | Packet & QoS exposes classifiers and actions only when the running kernel and `tc` frontend probes pass; app-owned rules can target ingress or egress | Rules use reserved preferences/handles, reject shell syntax, preserve unrelated filters, and warn before disruptive actions. Android clsact hooks are not flushed. BPF/cgroup filters still require a valid program or cgroup context. |
| TCP congestion control | Existing Packet & QoS selector; live algorithm and available set shown | Algorithm choice is workload-dependent; no “optimal” score is inferred. |
| BBR source tuning | Kernel Features reports the source's 25 s min-RTT window, 30 ms ProbeRTT, and 16-packet cwnd floor while BBR is active | These are build-time constants, not runtime controls; no claim of independently measured latency improvement. |
| Schedutil / MediaTek syslimiter | New audit panel shows live up/down limits and force-disable state; existing controls remain in Kernel Tuning | These knobs do not override PPM, other vendor thermal limits, or hardware protection. |
| WireGuard | Kernel support and `wg` command reported separately | The device currently lacks the `wg` userspace tool; app does not pretend a tunnel is configured. |
| IPVS | Kernel support and `ipvsadm` reported separately | No `ipvsadm` means there is no current app-managed virtual service. |
| CAN / vCAN | Config, interfaces, and `can-utils` reported separately | No interface or tools means no CAN traffic can be sent/received from the app. |
| USB Ethernet | RTL8152, AX88179, CDC-NCM, and RNDIS-host build support shown | Driver support is not evidence that a USB adapter is attached. |
| USB CD-ROM / BICR | New USB Boot Media screen validates an El Torito ISO, selects a free read-only loop device, enters Samsung `bicr,adb`, and offers Stop/Restore to the previous USB composition | USB tether/MTP and ADB can disconnect. Samsung init briefly binds loop0 before the app unbinds/rebinds the LUN; on this boot loop0 is an Android APEX. PC firmware must support USB optical boot, and Secure Boot depends on the ISO and PC policy. No BICR mode switch was performed during validation. |
| UVC/video, DVB, USB serial, HID | Config support plus device-node/controller counts | Internal `/dev/video*` nodes do not prove an external UVC camera; DVB/serial/controller support still needs attached hardware and tools. |
| CIFS/NFS, namespaces/cgroups, ARM crypto | Build support and basic runtime indicators shown; CFS bandwidth, device/freezer controllers, IPC, POSIX queues, and BFQ are surfaced | Mounting filesystems, launching containers, and consuming crypto APIs require compatible userspace and Android policy. BFQ is selectable in Kernel Tuning where the block device exposes it. |
| TTL/HL and bridge netfilter | Config targets and live sysctl values shown | A compiled netfilter target does not prove a matching firewall rule is installed. |
| ZRAM | Live compressor and size shown | This is observational; the app does not change compression policy automatically. |
| Dynamic fsync | Live state and a gated control shown | Enabling requires explicit confirmation; disabling does not persist unless another boot owner sets it. |
| KernelSU | Kernel config and `ksud` presence shown separately | Magisk root is not evidence that KernelSU userspace is installed or active. |

## App route audit

| Category | Route | Responsibility / compatibility notes |
| --- | --- | --- |
| Home | Overview | Summary and opt-in monitor control. |
| Performance | Performance Master | Existing Android/kernel performance controls; hidden tether-offload writes were removed. |
| Performance | Kernel Tuning | CPU, PPM/syslimiter, schedutil, ZRAM, I/O, and steering controls; renamed from the misleading “Kernel 2GHz.” |
| Performance | Kernel Features | New compiled/runtime/userspace capability audit; manual refresh only. |
| Performance | IPC Namespace | Exposes supported namespace/IPC controls. |
| Performance | Wake & Sleep | Existing wake/sleep and sensor controls. |
| Cellular | Modem Status | Existing Android/RIL telemetry; no direct modem-band capability is inferred from kernel config. |
| Cellular | 5G Bands | Existing Android/vendor modem control path; the kernel feature panel does not claim that root alone unlocks modem firmware controls. |
| Cellular | Carrier & NVRAM | Existing vendor/carrier-facing controls. |
| Cellular | IMS / VoLTE | Existing Android/RIL status and controls. |
| Network | Wi-Fi Client | Existing Android Wi-Fi client controls. |
| Network | Wireless Hotspot | MSS and tether-offload switches now call isolated operations instead of changing unrelated stealth settings. |
| Network | Wired Tether | Replaced fabricated “health %” and unconditional hardware-offload success with live Android BPF state, downstream-error count, interface MTUs, and tunables. Tuning no longer forces MTU 1500. |
| Network | USB Ethernet | Existing interface/bridge and discovery controls; Android remains the DHCP/tether owner. |
| Network | Packet & QoS | Live-supported egress qdiscs and per-interface options, app-owned ingress/egress classifier-action rules, TCP congestion control, ECN/DSCP, MSS, MTU, and bounded socket tuning; RX shaping remains subject to Android clsact/tethering ownership. |
| Network | Net Tools | Existing live interface read/edit path and persisted interface overrides. |
| Tools | ADB Master | Existing ADB daemon and transport controls. |
| Tools | USB Boot Media | New BICR boot-ISO controls; read-only attach, explicit USB-outage confirmation, and prior-mode restore. |
| Tools | Battery ACC | Existing battery/accessory controls; live slate/full-capacity/current-USB sysfs nodes were verified on-device. |
| Tools | Secret Codes | Existing code launcher. |
| Tools | Advanced AT | Existing advanced modem command entry. |

Visible-screen polling is lifecycle-scoped; screen loops stop when the app is backgrounded. The separate foreground monitor continues only when the user explicitly enables it. The kernel feature audit itself is read-once/manual-refresh and does not add background polling.

## Ownership corrections

- The Magisk service no longer forces Android's `tether_offload_disabled` setting off or on. Performance profiles also stop silently disabling native tether offload; the explicit hotspot control remains available.
- The Magisk service no longer installs a global duplicate TCP MSS clamp. The app's `GNM_MSS` chain owns its optional MSS-to-PMTU rule, and the Hotspot toggle no longer calls a carrier-bypass routine.
- Tether tuning leaves `eth0`, `swlan0`, and AP MTUs untouched, so it cannot overwrite an MTU selected in Net Tools.
- HTB accepts bounded rate/burst inputs, refuses multiqueue root devices, verifies the active qdisc/class, stores its parameters, and reapplies only when the interface is present and non-`mq`; TBF remains gated by booted-kernel support.

## Known unresolved device issue

The current Android tethering dump reports the BPF service enabled while logging `OffloadHalHidlImpl` downstream add/remove failures. The app now reports that mismatch accurately; it does not patch Samsung's vendor offload HAL or claim a kernel-only fix. Resolving that requires tracing the live downstream address/route inputs and vendor HAL contract, then validating tethering after a controlled test.

## Packet & QoS audit (2026-11-12, kernel #6)

Read-only checks on connected SM-M326B `RZCR904AE4Z` confirmed kernel `4.14.186-27095505 #6`, `tc` iproute2 7.3.0, default qdisc `fq_codel`, and TCP congestion list `bbr bic reno cubic dctcp westwood hybla htcp illinois`.

- Live qdisc support includes CAKE, FQ/FQ-CoDel, HTB, TBF, PIE, MQPRIO, MULTIQ, NETEM, RED, GRED, SFQ, HHF, CODEL, PRIO, and FIFO variants. The app checks the active `/proc/config.gz` and the installed `tc` parser before exposing each choice.
- Live classifiers include flower, fw, matchall, cgroup, BPF, basic, and u32. Live actions include police, gact, mirred, nat, pedit, skbedit, csum, and BPF. The app uses bounded token editors and the tc parser; it does not permit shell syntax.
- The UI offers per-interface qdisc settings/presets, ingress or egress filter-rule construction, protocol/classifier/match/action fields, kernel-supported TCP congestion selection, ECN/DSCP, MSS, MTU, and bounded socket/backlog controls. Generic packet edits still require understanding the exact tc grammar and header/checksum consequences.
- NETEM is explicitly test-only, warns that delay/loss/reordering intentionally impair traffic, and is not saved for boot. Dangerous filter actions require acknowledgment; app-owned rules use reserved priorities/handles and do not flush Android clsact hooks or unrelated filters.
- Companion qdisc persistence records a normalized snapshot of the applied live hierarchy. Its periodic network-override pass only reapplies a qdisc when that state changes, avoiding the previous repeated `tc qdisc replace` queue resets while still recovering after Android recreates an interface/qdisc.
- Ingress shaping is not presented as a generic safe rate-control switch. Android already owns clsact/tethering hooks on relevant interfaces; IFB redirect or mirror rules need coordination with tether offload and must be validated per interface before use.
- Packet bytes, arbitrary TCP flags/sequence values, fragmentation, and end-to-end “speed” are not universal qdisc settings. `pedit`/`csum` are advanced explicit actions, not safe blanket header editors. GRO/GSO/TSO remain driver-specific and require usable `ethtool` or vendor controls.
- Queue counters are cumulative scheduler/interface counters, not packet-loss percentages. Large socket buffers, queue limits, or shaping rates can increase delay; measure latency and throughput under load before keeping a profile.
