# ==============================================================================
# Restore-Default-PC.ps1
# Automatically requests Administrator privileges (UAC) and reverts
# Apply-LowLatency-PC.ps1 back to Windows defaults.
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

try {
    Write-Host "Running with Administrator privileges." -ForegroundColor Green

    Write-Host "=== [1/4] Restoring USB selective suspend & PCIe ASPM (AC) ===" -ForegroundColor Cyan
    powercfg /setacvalueindex SCHEME_CURRENT 2a737441-1930-4402-8d77-b2bebba308a3 48e6b7a6-50f5-4782-a5d4-53bb8f07e226 1
    powercfg /setacvalueindex SCHEME_CURRENT SUB_PCIEXPRESS ASPM 2
    powercfg /setactive SCHEME_CURRENT

    Write-Host "=== [2/4] Restoring USB Root Hub / xHCI power management ===" -ForegroundColor Cyan
    if (Test-Path $backupPath) {
        $backup = Get-Content -Path $backupPath -Raw | ConvertFrom-Json
        $names = @($backup.DisabledUsbInstances)
        Get-CimInstance -Namespace root\WMI -ClassName MSPower_DeviceEnable -ErrorAction SilentlyContinue |
            Where-Object { $names -contains $_.InstanceName } |
            ForEach-Object {
                Set-CimInstance -InputObject $_ -Property @{ Enable = $true } -ErrorAction SilentlyContinue
                Write-Host "  Restored power-off: $($_.InstanceName)"
            }
        Remove-Item -Path $backupPath -Force -ErrorAction SilentlyContinue
    }
    else {
        Write-Host "  No backup file found ($backupPath); skipping USB hub restore." -ForegroundColor DarkGray
    }

    Write-Host "=== [3/4] Restoring Network Throttling, RSC, Packet Coalescing & UDP Offloads ===" -ForegroundColor Cyan
    Set-ItemProperty -Path 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile' -Name 'NetworkThrottlingIndex' -Type DWord -Value 10 -Force
    Set-ItemProperty -Path 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Multimedia\SystemProfile' -Name 'SystemResponsiveness' -Type DWord -Value 20 -Force
    netsh int tcp set global rsc=enabled
    netsh int udp set global uro=enabled uso=enabled
    Set-NetOffloadGlobalSetting -PacketCoalescingFilter Enabled -ErrorAction SilentlyContinue

    Write-Host "=== [4/4] Removing custom TCPNoDelay / ACK registry overrides ===" -ForegroundColor Cyan
    $adapters = Get-NetAdapter | Where-Object { $_.InterfaceDescription -match 'NDIS|SAMSUNG' }
    foreach ($a in $adapters) {
        $reg = "HKLM:\SYSTEM\CurrentControlSet\Services\Tcpip\Parameters\Interfaces\$($a.InterfaceGuid)"
        if (Test-Path $reg) {
            Remove-ItemProperty -Path $reg -Name 'TcpAckFrequency', 'TCPNoDelay', 'TcpDelAckTicks' -ErrorAction SilentlyContinue
            Write-Host "  Restored: $($a.Name) ($($a.InterfaceDescription))"
        }
    }

    Write-Host "`nRestored Windows default network & power settings." -ForegroundColor Green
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
