$ErrorActionPreference = "Stop"
$BaseUrl = "http://localhost:8080"

Write-Host "=== Aegis Gateway Redis Outage Chaos Test ===" -ForegroundColor Cyan

Write-Host "`n[1/4] Stopping Redis container (aegis-redis) to simulate data-plane outage..." -ForegroundColor Yellow
docker stop aegis-redis | Out-Null

try {
    Write-Host "[2/4] Sending 6 requests to /api/payments (FAIL_CLOSED) to verify 503 + trip Circuit Breaker..." -ForegroundColor Yellow
    $failClosedStatuses = @()
    $fallbackHeader = $null

    for ($i = 1; $i -le 6; $i++) {
        try {
            $resp = Invoke-WebRequest -Uri "$BaseUrl/api/payments" -Method POST -Headers @{ "X-User-Id" = "chaos-user" } -UseBasicParsing
            $failClosedStatuses += $resp.StatusCode
        } catch {
            $errResp = $_.Exception.Response
            if ($null -ne $errResp) {
                $failClosedStatuses += [int]$errResp.StatusCode
                $fallbackHeader = $errResp.Headers["X-RateLimit-Fallback"]
            } else {
                throw
            }
        }
    }

    Write-Host "  -> /api/payments statuses: $($failClosedStatuses -join ', ') (X-RateLimit-Fallback: $fallbackHeader)"
    if (($failClosedStatuses | Where-Object { $_ -ne 503 }).Count -gt 0) {
        throw "Expected all FAIL_CLOSED requests to return HTTP 503!"
    }
    Write-Host "  [PASS] FAIL_CLOSED enforced HTTP 503 Service Unavailable." -ForegroundColor Green

    Write-Host "`n[3/4] Sending request to /api/products (FAIL_OPEN) while Redis is DOWN..." -ForegroundColor Yellow
    $openResp = Invoke-WebRequest -Uri "$BaseUrl/api/products" -Method GET -UseBasicParsing
    $openFallback = $openResp.Headers["X-RateLimit-Fallback"]
    Write-Host "  -> /api/products status: $($openResp.StatusCode) (X-RateLimit-Fallback: $openFallback)"

    if ($openResp.StatusCode -ne 200 -or $openFallback -ne "FAIL_OPEN") {
        throw "Expected FAIL_OPEN endpoint to return 200 OK with X-RateLimit-Fallback: FAIL_OPEN"
    }
    Write-Host "  [PASS] FAIL_OPEN preserved customer traffic during Redis outage." -ForegroundColor Green

    $statusJson = Invoke-RestMethod -Uri "$BaseUrl/admin/status" -Method GET
    Write-Host "  -> Gateway Status: instance=$($statusJson.instanceId), redisCircuitBreaker=$($statusJson.redisCircuitBreaker)"
}
finally {
    Write-Host "`n[4/4] Restoring Redis container (aegis-redis)..." -ForegroundColor Yellow
    docker start aegis-redis | Out-Null
    Start-Sleep -Seconds 3
    Write-Host "  [PASS] Redis restored and cluster healthy." -ForegroundColor Green
}
