param(
  [Parameter(Mandatory = $true)]
  [string]$ExePath
)

$ErrorActionPreference = 'Stop'
$resolved = (Resolve-Path -LiteralPath $ExePath).Path
$key = 'HKCU:\Software\Classes\hfc'

New-Item -Path "$key\shell\open\command" -Force | Out-Null
Set-Item -Path $key -Value 'URL:HTTP File Client'
New-ItemProperty -Path $key -Name 'URL Protocol' -Value '' -PropertyType String -Force | Out-Null
Set-Item -Path "$key\shell\open\command" -Value ('"{0}" "%1"' -f $resolved)

Write-Output "Registered hfc:// for $resolved"
Write-Output 'Example: hfc://open?folder=D:\work\api&file=sample.http&name=login'
