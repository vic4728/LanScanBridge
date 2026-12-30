# Adds (or removes) Windows Firewall inbound rules for LanScan Bridge on Private/Domain networks.
# Run from an elevated PowerShell:  .\scripts\firewall-allow.ps1   (add)
#                                   .\scripts\firewall-allow.ps1 -Remove
param(
    [switch]$Remove
)

$ErrorActionPreference = "Stop"
$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw "Please run this script as Administrator."
}

$rules = @(
    @{ Name = "LanScan Bridge (UDP 45678)"; Protocol = "UDP"; Port = 45678 },
    @{ Name = "LanScan Bridge (TCP 45679)"; Protocol = "TCP"; Port = 45679 }
)

foreach ($rule in $rules) {
    if ($Remove) {
        Remove-NetFirewallRule -DisplayName $rule.Name -ErrorAction SilentlyContinue
        Write-Host "Removed: $($rule.Name)"
    } else {
        Remove-NetFirewallRule -DisplayName $rule.Name -ErrorAction SilentlyContinue
        New-NetFirewallRule -DisplayName $rule.Name -Direction Inbound -Action Allow `
            -Protocol $rule.Protocol -LocalPort $rule.Port -Profile Private, Domain | Out-Null
        Write-Host "Added: $($rule.Name) ($($rule.Protocol) $($rule.Port), Private/Domain)"
    }
}
