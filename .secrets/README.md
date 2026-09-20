# Local Compose secrets

Secret files in this directory are ignored by Git. Create them before starting
Compose; never commit their values.

```powershell
New-Item -ItemType Directory -Force .secrets | Out-Null
function New-RandomSecretFile($path) {
  $bytes = New-Object byte[] 32
  [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
  [Convert]::ToBase64String($bytes) | Set-Content $path
}
New-RandomSecretFile .secrets/postgres_admin_password
New-RandomSecretFile .secrets/identity_db_password
New-RandomSecretFile .secrets/community_db_password
New-RandomSecretFile .secrets/internal_shared_secret
New-RandomSecretFile .secrets/join_code_hmac_secret
Get-Random -Minimum 1000 -Maximum 10000 | Set-Content .secrets/activation_fixed_code
Set-Content .secrets/auth0_client_secret
```

Replace the empty Auth0 client secret with the value from Auth0 locally. The
database init script reads password files without printing their contents.
