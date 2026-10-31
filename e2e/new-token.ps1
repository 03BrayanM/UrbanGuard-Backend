<#
.SYNOPSIS
    Firma un JWT de prueba para los servicios del stack E2E.

.DESCRIPTION
    run-e2e.ps1 -Keep persiste la clave RSA en <temp>\urbanguard-e2e\e2e-key.json.
    Este script la reutiliza para emitir tokens nuevos cuando el del run caduca.
    El token va dirigido al issuer del stub (host.docker.internal:9099), que es el
    que los servicios validan.

    ASCII puro: Windows PowerShell 5.1 lee los .ps1 sin BOM como ANSI.

.EXAMPLE
    pwsh -File e2e/new-token.ps1 -KeyFile "$env:TEMP\urbanguard-e2e\e2e-key.json"
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$KeyFile,
    [string]$Issuer = 'http://host.docker.internal:9099',
    [string]$Audience = 'https://api.urbanguard.co',
    [string]$Sub = 'auth0|e2e-admin',
    [int]$TtlMinutes = 120
)

$ErrorActionPreference = 'Stop'

function ConvertTo-B64Url([byte[]]$bytes) {
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

function ConvertFrom-B64Url([string]$text) {
    $value = $text.Replace('-', '+').Replace('_', '/')
    while ($value.Length % 4 -ne 0) { $value += '=' }
    return [Convert]::FromBase64String($value)
}

$key = Get-Content $KeyFile -Raw | ConvertFrom-Json

$parameters = New-Object System.Security.Cryptography.RSAParameters
$parameters.Modulus = ConvertFrom-B64Url $key.n
$parameters.Exponent = ConvertFrom-B64Url $key.e
$parameters.D = ConvertFrom-B64Url $key.d
$parameters.P = ConvertFrom-B64Url $key.p
$parameters.Q = ConvertFrom-B64Url $key.q
$parameters.DP = ConvertFrom-B64Url $key.dp
$parameters.DQ = ConvertFrom-B64Url $key.dq
$parameters.InverseQ = ConvertFrom-B64Url $key.qi

$rsa = [System.Security.Cryptography.RSA]::Create()
$rsa.ImportParameters($parameters)

$header = @{ alg = 'RS256'; typ = 'JWT'; kid = $key.kid } | ConvertTo-Json -Compress
$now = [DateTimeOffset]::UtcNow
$payload = @{
    iss = $Issuer
    aud = $Audience
    sub = $Sub
    iat = $now.ToUnixTimeSeconds()
    exp = $now.AddMinutes($TtlMinutes).ToUnixTimeSeconds()
} | ConvertTo-Json -Compress

$signingInput = "$(ConvertTo-B64Url ([Text.Encoding]::UTF8.GetBytes($header)))." +
    "$(ConvertTo-B64Url ([Text.Encoding]::UTF8.GetBytes($payload)))"
$signature = $rsa.SignData(
    [Text.Encoding]::UTF8.GetBytes($signingInput),
    [Security.Cryptography.HashAlgorithmName]::SHA256,
    [Security.Cryptography.RSASignaturePadding]::Pkcs1)

Write-Output "$signingInput.$(ConvertTo-B64Url $signature)"
