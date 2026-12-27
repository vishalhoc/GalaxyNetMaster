# ==============================================================================
# Apply-LowLatency-PC.ps1
# Automatically requests Administrator privileges (UAC) to fix Windows PC
# upload bufferbloat and USB/PCIe wakeup jitter on tethered SM-M326B.
# Use Restore-Default-PC.ps1 to revert everything cleanly.
# ==============================================================================

param(
    [switch]$NoPause
)

$ErrorActionPreference = 'Continue'

function Test-IsAdmin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = [Security.Principal.WindowsPrincipal]$identity
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

if (-not (Test-IsAdmin)) {
    Write-Host "Requesting Administrator privileges (UAC prompt)..." -ForegroundColor Yellow
    $scriptPath = $PSCommandPath
    if (-not $scriptPath) {
        $scriptPath = $MyInvocation.MyCommand.Path
    }
    if (-not $scriptPath) {
        Write-Host "ERROR: Cannot determine script path for self-elevation. Save and run this .ps1 file directly." -ForegroundColor Red
        if (-not $NoPause) { Read-Host "Press Enter to exit" | Out-Null }
        exit 1
    }

    $psExe = (Get-Process -Id $PID).Path
    $argList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$scriptPath`"")
    if ($NoPause) { $argList += '-NoPause' }

    try {
        $proc = Start-Process -FilePath $psExe -Verb RunAs -ArgumentList $argList -Wait -PassThru
        exit $proc.ExitCode
    }
    catch {
        Write-Host "ERROR: Administrator elevation was cancelled or denied ($($_.Exception.Message))." -ForegroundColor Red
        if (-not $NoPause) { Read-Host "Press Enter to exit" | Out-Null }
        exit 1
    }
}

$backupPath = Join-Path $env:LOCALAPPDATA 'gnm-pc-tuning-backup.json'
$disabledUsbInstances = @()

try {
    Write-Host "Running with Administrator privileges." -ForegroundColor Green
    Write-Host "=== [1/6] Disabling USB selective suspend & PCIe ASPM (AC) ===" -ForegroundColor Cyan
    powercfg /setacvalueindex SCHEME_CURRENT 2a737441-1930-4402-8d77-b2bebba308a3 48e6b7a6-50f5-4782-a5d4-53bb8f07e226 0
    powercfg /setacvalueindex SCHEME_CURRENT SUB_PCIEXPRESS ASPM 0
    powercfg /setactive SCHEME_CURRENT

    Write-Host "=== [2/6] Disabling USB Root Hub / xHCI power-off ===" -ForegroundColor Cyan
    $usbDevs = Get-CimInstance -Namespace root\WMI -ClassName MSPower_DeviceEnable -ErrorAction SilentlyContinue |
        Where-Object { $_.InstanceName -match 'ROOT_HUB30|VID_0424|DEV_9A13|DEV_A0ED' -and $_.Enable -eq $true }
    foreach ($dev in $usbDevs) {
        try {
            Set-CimInstance -InputObject $dev -Property @{ Enable = $false } -ErrorAction Stop
            $disabledUsbInstances += $dev.InstanceName
            Write-Host "  Disabled power-off: $($dev.InstanceName)"
        }
        catch {
            Write-Host "  Skipped (protected/unsupported): $($dev.InstanceName)" -ForegroundColor DarkYellow
        }
    }
    if ($disabledUsbInstances.Count -gt 0) {
        @{ DisabledUsbInstances = $disabledUsbInstances; SavedAt = (Get-Date).ToString('o') } |
            ConvertTo-Json | Set-Content -Path $backupPath -Encoding UTF8 -Force
        Write-Host "  Saved USB backup to: $backupPath" -ForegroundColor DarkGray
    }
    else {
        Write-Host "  No matching USB devices needed changes (already disabled or none matched)." -ForegroundColor DarkGray
    }

    Write-Host "=== [3/6] Disabling Windows Multimedia Network Throttling ===" -ForegroundColor Cyan
    Set-ItemProperty -Path 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile' -Name 'NetworkThrottlingIndex' -Type DWord -Value 0xffffffff -Force
    Set-ItemProperty -Path 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile' -Name 'SystemResponsiveness' -Type DWord -Value 0 -Force

    Write-Host "=== [4/6] Disabling RSC, Packet Coalescing & UDP Offload Batching ===" -ForegroundColor Cyan
    netsh int tcp set global rsc=disabled
    netsh int udp set global uro=disabled uso=disabled
    Set-NetOffloadGlobalSetting -PacketCoalescingFilter Disabled -ErrorAction SilentlyContinue

    Write-Host "=== [5/6] Applying TCPNoDelay & Immediate ACK on active USB RNDIS adapter ===" -ForegroundColor Cyan
    $adapters = Get-NetAdapter | Where-Object { $_.Status -eq 'Up' -and $_.InterfaceDescription -match 'NDIS|SAMSUNG' }
    if (-not $adapters) {
        Write-Host "  WARNING: No active USB RNDIS / SAMSUNG adapter found. Connect USB tethering and re-run for step 5." -ForegroundColor Yellow
    }
    foreach ($a in $adapters) {
        $reg = "HKLM:\SYSTEM\CurrentControlSet\Services\Tcpip\Parameters\Interfaces\$($a.InterfaceGuid)"
        if (Test-Path $reg) {
            Set-ItemProperty -Path $reg -Name 'TcpAckFrequency' -Type DWord -Value 1 -Force
            Set-ItemProperty -Path $reg -Name 'TCPNoDelay' -Type DWord -Value 1 -Force
            Set-ItemProperty -Path $reg -Name 'TcpDelAckTicks' -Type DWord -Value 0 -Force
            Write-Host "  Tuned: $($a.Name) ($($a.InterfaceDescription))"
        }
    }

    Write-Host "=== [6/6] Verification ===" -ForegroundColor Green
    powercfg /q SCHEME_CURRENT 2a737441-1930-4402-8d77-b2bebba308a3 48e6b7a6-50f5-4782-a5d4-53bb8f07e226 | Select-String 'Current AC'
    powercfg /q SCHEME_CURRENT SUB_PCIEXPRESS ASPM | Select-String 'Current AC'
    Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile' | Select-Object NetworkThrottlingIndex, SystemResponsiveness | Format-Table -AutoSize
    netsh int tcp show global | Select-String 'Coalescing'
    netsh int udp show global
    Get-NetOffloadGlobalSetting | Select-Object ReceiveSegmentCoalescing, PacketCoalescingFilter | Format-Table -AutoSize

    Write-Host "`nDONE! Re-run heavy_load_bench.py or reboot PC to verify full improvement." -ForegroundColor Green
    Write-Host "To revert anytime, run Restore-Default-PC.ps1." -ForegroundColor DarkGray
}
catch {
    Write-Host "`nERROR: $($_.Exception.Message)" -ForegroundColor Red
    if (-not $NoPause) { Read-Host "Press Enter to exit" | Out-Null }
    exit 1
}

if (-not $NoPause) {
    Write-Host ""
    Read-Host "Press Enter to close this window" | Out-Null
}
