<#
.SYNOPSIS
    E2E de la notificacion al residente cuando su PQRS se cierra (RESOLVED o REJECTED).

.DESCRIPTION
    Levanta un stack minimo (PostgreSQL + RabbitMQ + community-service +
    notification-service), sustituye Auth0 e identity-service por un stub local y
    comprueba la cadena completa:

        PATCH /status  ->  evento community.pqrs.status_changed  ->  RabbitMQ
        ->  notification-service  ->  inbox_notifications + delivery SENT + push (log)

    Requiere las imagenes ya construidas (el propio script las construye salvo -SkipBuild):
        docker build -t urbanguard-backend-community-service:e2e    services/community-service
        docker build -t urbanguard-backend-notification-service:e2e services/notification-service

    Compatible con Windows PowerShell 5.1 y PowerShell 7. El archivo es ASCII puro a
    proposito: 5.1 lee los .ps1 sin BOM como ANSI y los caracteres decorativos se
    decodifican como comillas tipograficas. Las llamadas a docker se hacen con
    Invoke-Native para que su stderr no se convierta en excepcion (5.1 + EAP=Stop).

.PARAMETER Keep
    No derriba el stack al terminar (util para inspeccionar los contenedores).

.PARAMETER SkipBuild
    No reconstruye las imagenes (por defecto las construye para probar la compilacion).

.EXAMPLE
    pwsh -File e2e/run-e2e.ps1
    pwsh -File e2e/run-e2e.ps1 -Keep
#>
[CmdletBinding()]
param(
    [switch]$Keep,
    [switch]$SkipBuild,
    [int]$StartupTimeoutSeconds = 240
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$backend = Split-Path -Parent $here
$composeFile = Join-Path $here 'docker-compose.e2e.yml'
$work = Join-Path ([System.IO.Path]::GetTempPath()) 'urbanguard-e2e'
New-Item -ItemType Directory -Force -Path $work | Out-Null

$jwksPath = Join-Path $work 'jwks.json'
$keyFile = Join-Path $work 'e2e-key.json'
$manualFile = Join-Path $work 'manual-env.json'
$stubLog = Join-Path $work 'stub.log'
$envFile = Join-Path $work 'e2e.env'
$stubOut = Join-Path $work 'stub.out.log'
$stubErr = Join-Path $work 'stub.err.log'

# Fixtures compartidas con e2e/seed/*.sql
$ComplexId = '11111111-1111-4111-8111-111111111111'
$AdminId = '22222222-2222-4222-8222-222222222222'
$ResidentId = '33333333-3333-4333-8333-333333333333'
$PqrsResolved = '44444444-4444-4444-8444-444444444444'
$PqrsRejected = '44444444-4444-4444-8444-444444444445'
$PqrsInProgress = '44444444-4444-4444-8444-444444444446'
$SelfPqrs = '44444444-4444-4444-8444-444444444447'
$Issuer = 'http://host.docker.internal:9099'
$Audience = 'https://api.urbanguard.co'
$CommunityBase = 'http://localhost:58082'
$NotificationBase = 'http://localhost:58084'

$composeArgs = @('compose', '-f', $composeFile, '--env-file', $envFile, '-p', 'urbanguard-e2e')
$passed = 0
$failures = [System.Collections.Generic.List[string]]::new()
$stub = $null
$token = $null

function Write-Section([string]$title) {
    Write-Host ''
    Write-Host "-- $title " -NoNewline -ForegroundColor Cyan
    Write-Host ('-' * [Math]::Max(0, 72 - $title.Length)) -ForegroundColor DarkGray
}

function Assert-Equal([string]$label, $expected, $actual) {
    if ("$expected" -eq "$actual") {
        Write-Host "  PASS  $label" -ForegroundColor Green
        $script:passed++
    } else {
        Write-Host "  FAIL  $label" -ForegroundColor Red
        Write-Host "        esperado: $expected" -ForegroundColor DarkGray
        Write-Host "        obtenido: $actual" -ForegroundColor DarkGray
        $script:failures.Add($label)
    }
}

function Assert-Contains([string]$label, [string]$haystack, [string]$needle) {
    if ($haystack -and $haystack.Contains($needle)) {
        Write-Host "  PASS  $label" -ForegroundColor Green
        $script:passed++
    } else {
        Write-Host "  FAIL  $label" -ForegroundColor Red
        Write-Host "        se esperaba encontrar: $needle" -ForegroundColor DarkGray
        $script:failures.Add($label)
    }
}

function Write-Utf8NoBom([string]$path, [string]$content) {
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($path, $content, $utf8)
}

function ConvertTo-B64Url([byte[]]$bytes) {
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

<#
    Ejecuta un proceso nativo sin pasar por el pipeline de PowerShell: en 5.1
    una linea de stderr del proceso hijo se convierte en NativeCommandError y,
    con $ErrorActionPreference = 'Stop', en excepcion (el progreso de
    'docker compose' va por stderr). Se usa System.Diagnostics.Process con la
    salida y el error redirigidos, y lectura asincrona para no bloquear.
#>
function Invoke-Native([string]$file, [string[]]$arguments, [string]$stdinText = $null) {
    $quoted = @()
    foreach ($argument in $arguments) {
        if ($argument -match '\s') { $quoted += '"' + $argument + '"' } else { $quoted += $argument }
    }
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $file
    $startInfo.Arguments = ($quoted -join ' ')
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.RedirectStandardInput = ($null -ne $stdinText)
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    [void]$process.Start()
    $stdoutTask = $process.StandardOutput.ReadToEndAsync()
    $stderrTask = $process.StandardError.ReadToEndAsync()
    if ($null -ne $stdinText) {
        $process.StandardInput.Write($stdinText)
        $process.StandardInput.Close()
    }
    $process.WaitForExit()
    return [pscustomobject]@{
        ExitCode = $process.ExitCode
        Output   = ($stdoutTask.Result + $stderrTask.Result)
    }
}

function Invoke-Psql([string]$database, [string]$sql) {
    $arguments = $composeArgs + @('exec', '-T', 'postgres', 'psql', '-U', 'postgres',
        '-d', $database, '-t', '-A', '-v', 'ON_ERROR_STOP=1')
    $result = Invoke-Native 'docker' $arguments $sql
    if ($result.ExitCode -ne 0) {
        throw "psql ($database) fallo: $($result.Output.Trim())"
    }
    return $result.Output.Trim()
}

function Invoke-Seed([string]$database, [string]$file) {
    $arguments = $composeArgs + @('exec', '-T', 'postgres', 'psql', '-U', 'postgres',
        '-d', $database, '-v', 'ON_ERROR_STOP=1', '-q')
    $result = Invoke-Native 'docker' $arguments (Get-Content $file -Raw)
    if ($result.ExitCode -ne 0) {
        throw "seed ($database) fallo para ${file}: $($result.Output.Trim())"
    }
}

function Wait-Http([string]$url, [string]$name, [int]$timeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $response = Invoke-WebRequest -Uri $url -TimeoutSec 4 -UseBasicParsing -ErrorAction Stop
            if ($response.StatusCode -eq 200) { return $true }
        } catch {
            Start-Sleep -Milliseconds 700
        }
    }
    throw "Timeout esperando $name en $url"
}

function Wait-Scalar([string]$database, [string]$sql, [int]$expected, [int]$timeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    $last = -1
    while ((Get-Date) -lt $deadline) {
        $last = [int](Invoke-Psql $database $sql)
        if ($last -eq $expected) { return $last }
        Start-Sleep -Milliseconds 800
    }
    return $last
}

function Invoke-StatusPatch([string]$pqrsId, [string]$status, [string]$response) {
    $body = @{ status = $status; response = $response } | ConvertTo-Json -Compress
    $uri = "$CommunityBase/api/complexes/$ComplexId/pqrs/$pqrsId/status"
    try {
        $result = Invoke-WebRequest -Method Patch -Uri $uri -UseBasicParsing -TimeoutSec 20 `
            -Headers @{ Authorization = "Bearer $script:token" } `
            -ContentType 'application/json' -Body $body
        return [pscustomobject]@{ Status = [int]$result.StatusCode; Body = $result.Content }
    } catch {
        $statusCode = 0
        if ($_.Exception.Response) { $statusCode = [int]$_.Exception.Response.StatusCode }
        return [pscustomobject]@{ Status = $statusCode; Body = "$($_.ErrorDetails.Message)" }
    }
}

function New-E2eToken([System.Security.Cryptography.RSA]$rsa, [string]$keyId) {
    $header = @{ alg = 'RS256'; typ = 'JWT'; kid = $keyId } | ConvertTo-Json -Compress
    $now = [DateTimeOffset]::UtcNow
    $payload = @{
        iss = $Issuer
        aud = $Audience
        sub = 'auth0|e2e-admin'
        iat = $now.ToUnixTimeSeconds()
        exp = $now.AddHours(1).ToUnixTimeSeconds()
    } | ConvertTo-Json -Compress
    $signingInput = "$(ConvertTo-B64Url ([Text.Encoding]::UTF8.GetBytes($header)))." +
        "$(ConvertTo-B64Url ([Text.Encoding]::UTF8.GetBytes($payload)))"
    $signature = $rsa.SignData(
        [Text.Encoding]::UTF8.GetBytes($signingInput),
        [Security.Cryptography.HashAlgorithmName]::SHA256,
        [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    return "$signingInput.$(ConvertTo-B64Url $signature)"
}

# Arranque
Write-Host ''
Write-Host 'E2E - notificacion de cierre de PQRS' -ForegroundColor White
Write-Host "Directorio de trabajo: $work" -ForegroundColor DarkGray

try {
    Write-Section 'Preparando claves, JWKS y stub OIDC/identity'

    $rsa = [System.Security.Cryptography.RSA]::Create(2048)
    $private = $rsa.ExportParameters($true)
    $jwks = @{
        keys = @(@{
            kty = 'RSA'; kid = 'e2e'; use = 'sig'; alg = 'RS256'
            n = (ConvertTo-B64Url $private.Modulus)
            e = (ConvertTo-B64Url $private.Exponent)
        })
    } | ConvertTo-Json -Depth 5 -Compress
    Write-Utf8NoBom $jwksPath $jwks
    # La clave privada se persiste para poder firmar tokens nuevos con
    # e2e/new-token.ps1 (solo tiene sentido en local; el stub no es Auth0).
    $keyJson = @{
        kid = 'e2e'
        n = (ConvertTo-B64Url $private.Modulus)
        e = (ConvertTo-B64Url $private.Exponent)
        d = (ConvertTo-B64Url $private.D)
        p = (ConvertTo-B64Url $private.P)
        q = (ConvertTo-B64Url $private.Q)
        dp = (ConvertTo-B64Url $private.DP)
        dq = (ConvertTo-B64Url $private.DQ)
        qi = (ConvertTo-B64Url $private.InverseQ)
    } | ConvertTo-Json -Compress
    Write-Utf8NoBom $keyFile $keyJson
    $script:token = New-E2eToken -rsa $rsa -keyId 'e2e'
    Write-Host '  JWKS y JWT generados (RS256)' -ForegroundColor DarkGray

    $secrets = Join-Path $backend '.secrets'
    $envLines = @(
        "INTERNAL_SHARED_SECRET=$((Get-Content (Join-Path $secrets 'internal_shared_secret') -Raw).Trim())"
        "JOIN_CODE_HMAC_SECRET=$((Get-Content (Join-Path $secrets 'join_code_hmac_secret') -Raw).Trim())"
        "VISITOR_TOKEN_ENCRYPTION_KEY=$((Get-Content (Join-Path $secrets 'visitor_token_encryption_key') -Raw).Trim())"
    )
    Write-Utf8NoBom $envFile (($envLines -join "`n") + "`n")

    if (Test-Path $stubLog) { Remove-Item $stubLog -Force }
    $env:E2E_STUB_PORT = '9099'
    $env:E2E_ISSUER = $Issuer
    $env:E2E_JWKS_PATH = $jwksPath
    $env:E2E_ADMIN_ID = $AdminId
    $env:E2E_STUB_LOG = $stubLog
    $stub = Start-Process -FilePath 'python' `
        -ArgumentList (Join-Path $here 'stubs/oidc_identity_stub.py') `
        -PassThru -WindowStyle Hidden -RedirectStandardOutput $stubOut -RedirectStandardError $stubErr
    Wait-Http 'http://localhost:9099/health' 'el stub OIDC' 30 | Out-Null
    Write-Host "  stub escuchando (pid $($stub.Id))" -ForegroundColor DarkGray

    Write-Section 'Construyendo imagenes (compilacion limpia en JDK 21)'
    if (-not $SkipBuild) {
        $build = Invoke-Native 'docker' @('build', '-q', '-t', 'urbanguard-backend-community-service:e2e',
            (Join-Path $backend 'services/community-service'))
        if ($build.ExitCode -ne 0) { throw "fallo el build de community-service: $($build.Output.Trim())" }
        Write-Host '  community-service compilado' -ForegroundColor DarkGray
        $build = Invoke-Native 'docker' @('build', '-q', '-t', 'urbanguard-backend-notification-service:e2e',
            (Join-Path $backend 'services/notification-service'))
        if ($build.ExitCode -ne 0) { throw "fallo el build de notification-service: $($build.Output.Trim())" }
        Write-Host '  notification-service compilado' -ForegroundColor DarkGray
    }

    Write-Section 'Levantando el stack'
    Invoke-Native 'docker' ($composeArgs + @('down', '-v', '--remove-orphans')) | Out-Null
    # Docker Desktop borra la red de forma asincrona: recrearla de inmediato falla.
    $networkDeadline = (Get-Date).AddSeconds(30)
    while ((Get-Date) -lt $networkDeadline) {
        $networks = (Invoke-Native 'docker' @('network', 'ls', '--filter', 'name=urbanguard-e2e_default', '-q')).Output
        if (-not $networks.Trim()) { break }
        Start-Sleep -Milliseconds 500
    }
    $up = $null
    for ($attempt = 1; $attempt -le 6; $attempt++) {
        $up = Invoke-Native 'docker' ($composeArgs + @('up', '-d'))
        if ($up.ExitCode -eq 0) { break }
        Write-Host "  reintento $attempt de 'up'" -ForegroundColor Yellow
        Start-Sleep -Seconds 5
    }
    if ($up.ExitCode -ne 0) { throw "docker compose up fallo: $($up.Output.Trim())" }
    Wait-Http "$CommunityBase/actuator/health" 'community-service' $StartupTimeoutSeconds | Out-Null
    Write-Host '  community-service arriba' -ForegroundColor DarkGray
    Wait-Http "$NotificationBase/actuator/health" 'notification-service' $StartupTimeoutSeconds | Out-Null
    Write-Host '  notification-service arriba' -ForegroundColor DarkGray

    Write-Section 'Sembrando datos'
    Invoke-Seed 'urbanguard_community' (Join-Path $here 'seed/community.sql')
    Invoke-Seed 'urbanguard_notification' (Join-Path $here 'seed/notification.sql')
    Assert-Equal 'PQRS sembradas en estado SUBMITTED' '3' (Invoke-Psql 'urbanguard_community' "SELECT count(*) FROM pqrs WHERE status='SUBMITTED'")
    Assert-Equal 'token FCM del residente activo' '1' (Invoke-Psql 'urbanguard_notification' 'SELECT count(*) FROM device_tokens WHERE active')

    # Caso 1: RESOLVED notifica
    Write-Section 'Caso 1 - SUBMITTED a RESOLVED notifica al residente'
    $resolved = Invoke-StatusPatch $PqrsResolved 'RESOLVED' 'Se reparo la fuga del pasillo'
    Assert-Equal 'el PATCH responde 200' '200' $resolved.Status

    $count = Wait-Scalar 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE channel='pqrs'" 1 30
    Assert-Equal 'aviso persistido en la bandeja' '1' $count
    Assert-Equal 'el aviso es para el residente autor' $ResidentId (Invoke-Psql 'urbanguard_notification' "SELECT user_id FROM inbox_notifications WHERE channel='pqrs' LIMIT 1")
    Assert-Equal 'titulo del aviso' 'Tu PQRS fue resuelta' (Invoke-Psql 'urbanguard_notification' "SELECT title FROM inbox_notifications WHERE channel='pqrs' LIMIT 1")
    Assert-Contains 'el cuerpo incluye el asunto' (Invoke-Psql 'urbanguard_notification' "SELECT body FROM inbox_notifications WHERE channel='pqrs' LIMIT 1") 'Fuga de agua en el pasillo'
    Assert-Equal 'prioridad HIGH' 'HIGH' (Invoke-Psql 'urbanguard_notification' "SELECT priority FROM inbox_notifications WHERE channel='pqrs' LIMIT 1")
    Assert-Equal 'deep link al detalle de la PQRS' "urbanguard://pqrs/$PqrsResolved" (Invoke-Psql 'urbanguard_notification' "SELECT deep_link FROM inbox_notifications WHERE channel='pqrs' LIMIT 1")
    $dataJson = Invoke-Psql 'urbanguard_notification' "SELECT data_json FROM inbox_notifications WHERE channel='pqrs' LIMIT 1"
    Assert-Equal 'estado transportado en data' 'RESOLVED' ($dataJson | ConvertFrom-Json).status

    $deliveries = Wait-Scalar 'urbanguard_notification' 'SELECT count(*) FROM notification_deliveries' 1 20
    Assert-Equal 'entrega registrada' '1' $deliveries
    Assert-Equal 'envio marcado SENT' 'SENT' (Invoke-Psql 'urbanguard_notification' 'SELECT status FROM notification_deliveries LIMIT 1')

    $logs = (Invoke-Native 'docker' ($composeArgs + @('logs', '--no-color', 'notification-service'))).Output
    Assert-Contains 'push simulado en el log del servicio' $logs 'push simulado'
    Assert-Contains 'el push usa el canal pqrs' $logs 'canal=pqrs'
    Assert-Contains 'el evento se proceso' $logs 'tipo=community.pqrs.status_changed'

    Assert-Equal 'historial de la PQRS actualizado' 'RESOLVED' (Invoke-Psql 'urbanguard_community' "SELECT to_status FROM pqrs_status_history WHERE pqrs_id='$PqrsResolved'")

    # Caso 2: REJECTED notifica
    Write-Section 'Caso 2 - SUBMITTED a REJECTED notifica con su propio texto'
    $rejected = Invoke-StatusPatch $PqrsRejected 'REJECTED' 'No es competencia del conjunto'
    Assert-Equal 'el PATCH responde 200' '200' $rejected.Status
    Wait-Scalar 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE channel='pqrs'" 2 30 | Out-Null
    Assert-Equal 'segundo aviso en la bandeja' '2' (Invoke-Psql 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE channel='pqrs'")
    Assert-Equal 'titulo del rechazo' 'Tu PQRS fue rechazada' (Invoke-Psql 'urbanguard_notification' "SELECT title FROM inbox_notifications WHERE deep_link='urbanguard://pqrs/$PqrsRejected'")

    # Caso 3: IN_PROGRESS no notifica
    Write-Section 'Caso 3 - SUBMITTED a IN_PROGRESS no notifica'
    $inProgress = Invoke-StatusPatch $PqrsInProgress 'IN_PROGRESS' 'Estamos revisando el caso'
    Assert-Equal 'el PATCH responde 200' '200' $inProgress.Status
    Start-Sleep -Seconds 4
    Assert-Equal 'no aparecieron avisos nuevos' '2' (Invoke-Psql 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE channel='pqrs'")
    Assert-Equal 'solo se procesaron dos eventos' '2' (Invoke-Psql 'urbanguard_notification' 'SELECT count(*) FROM processed_events')

    # Caso 4: una PQRS terminal no vuelve a notificar
    Write-Section 'Caso 4 - reabrir una PQRS resuelta devuelve 409 y no notifica'
    $conflict = Invoke-StatusPatch $PqrsResolved 'IN_PROGRESS' 'Intento de reapertura'
    Assert-Equal 'el PATCH responde 409' '409' $conflict.Status
    Start-Sleep -Seconds 3
    Assert-Equal 'no hay aviso adicional' '2' (Invoke-Psql 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE channel='pqrs'")

    # Caso 5: el admin que cierra su propia PQRS no se auto-notifica
    Write-Section 'Caso 5 - sin auto-aviso cuando el autor es el administrador'
    $selfSql = "INSERT INTO pqrs (id, complex_id, author_id, type, subject, description, status, created_at, updated_at) " +
        "VALUES ('$SelfPqrs', '$ComplexId', '$AdminId', 'PETITION', " +
        "'PQRS del propio administrador', 'Radicada por el admin del conjunto', 'SUBMITTED', now(), now())"
    Invoke-Psql 'urbanguard_community' $selfSql | Out-Null
    $self = Invoke-StatusPatch $SelfPqrs 'RESOLVED' 'Me respondo a mi mismo'
    Assert-Equal 'el PATCH responde 200' '200' $self.Status
    Start-Sleep -Seconds 4
    Assert-Equal 'no se genero evento' '2' (Invoke-Psql 'urbanguard_notification' 'SELECT count(*) FROM processed_events')
    Assert-Equal 'la bandeja del admin sigue vacia' '0' (Invoke-Psql 'urbanguard_notification' "SELECT count(*) FROM inbox_notifications WHERE user_id='$AdminId'")
}
catch {
    Write-Host ''
    Write-Host "ERROR: $($_.Exception.Message)" -ForegroundColor Red
    $failures.Add("excepcion: $($_.Exception.Message)")
}
finally {
    Write-Section 'Resumen'
    Write-Host "  comprobaciones OK: $passed" -ForegroundColor Green
    if ($failures.Count -gt 0) {
        Write-Host "  comprobaciones KO: $($failures.Count)" -ForegroundColor Red
        $failures | ForEach-Object { Write-Host "    - $_" -ForegroundColor Red }
    }
    if (-not $Keep) {
        Invoke-Native 'docker' ($composeArgs + @('down', '-v', '--remove-orphans')) | Out-Null
        Write-Host '  stack derribado' -ForegroundColor DarkGray
        if ($stub) {
            Stop-Process -Id $stub.Id -Force -ErrorAction SilentlyContinue
            Write-Host '  stub detenido' -ForegroundColor DarkGray
        }
    } else {
        # -Keep: se deja todo en marcha para probar a mano. El stub (identity +
        # OIDC) debe seguir vivo: sin el, el PATCH no puede resolver el usuario.
        $manual = @{
            token           = $script:token
            communityBase   = $CommunityBase
            notificationBase = $NotificationBase
            complexId       = $ComplexId
            adminId         = $AdminId
            residentId      = $ResidentId
            issuer          = $Issuer
            audience        = $Audience
            keyFile         = $keyFile
            stubPid         = $(if ($stub) { $stub.Id } else { 0 })
        } | ConvertTo-Json
        Write-Utf8NoBom $manualFile $manual
        Write-Host "  stack en marcha: $CommunityBase  /  $NotificationBase" -ForegroundColor Yellow
        Write-Host "  token y variables: $manualFile" -ForegroundColor Yellow
        Write-Host "  renovar token: pwsh -File e2e/new-token.ps1 -KeyFile `"$keyFile`"" -ForegroundColor Yellow
        Write-Host "  parar todo: docker compose -f e2e/docker-compose.e2e.yml -p urbanguard-e2e down -v" -ForegroundColor DarkGray
        if ($stub) { Write-Host "              Stop-Process -Id $($stub.Id)   # stub OIDC/identity" -ForegroundColor DarkGray }
    }
}

if ($failures.Count -gt 0) { exit 1 } else { exit 0 }
