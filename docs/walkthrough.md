# Billing walkthrough

Start PostgreSQL and the application as described in the README. This example uses local HS256
tokens and simulated payments; it is not a production authentication setup.

For webhook delivery, provide a publicly reachable HTTPS reverse proxy you control that forwards
to `127.0.0.1:8089` on this machine. The application intentionally rejects localhost, private
addresses and redirects. The included Node.js receiver validates the HMAC and enforces a
five-minute freshness window. The proxy must forward the body and signature header unchanged.
Use a private development proxy and do not send production events or secrets through it.

In PowerShell, with `JWT_SECRET`, `JWT_ISSUER` and `JWT_AUDIENCE` still set as when starting the
application:

```powershell
function Encode-Url([byte[]]$bytes) {
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}
function New-LocalToken([string]$scope, [string]$tenantId) {
    $claims = @{
        sub = 'walkthrough'
        iss = $env:JWT_ISSUER
        aud = $env:JWT_AUDIENCE
        exp = [DateTimeOffset]::UtcNow.AddMinutes(30).ToUnixTimeSeconds()
        scope = $scope
    }
    if ($tenantId) { $claims.tenant_id = $tenantId }
    $header = Encode-Url ([Text.Encoding]::UTF8.GetBytes('{"alg":"HS256","typ":"JWT"}'))
    $payload = Encode-Url ([Text.Encoding]::UTF8.GetBytes(($claims | ConvertTo-Json -Compress)))
    $inputText = "$header.$payload"
    $hmac = [Security.Cryptography.HMACSHA256]::new([Convert]::FromBase64String($env:JWT_SECRET))
    try { $signature = Encode-Url ($hmac.ComputeHash([Text.Encoding]::UTF8.GetBytes($inputText))) }
    finally { $hmac.Dispose() }
    "$inputText.$signature"
}
function Send-Billing($method, $path, $headers, $body) {
    $requestArgs = @{ Method = $method; Uri = "http://localhost:8080$path"; Headers = $headers }
    if ($null -ne $body) {
        $requestArgs.ContentType = 'application/json'
        $requestArgs.Body = $body | ConvertTo-Json -Compress
    }
    Invoke-RestMethod @requestArgs
}

$suffix = [Guid]::NewGuid().ToString('N').Substring(0, 8)
$admin = @{ Authorization = "Bearer $(New-LocalToken 'billing:admin' '')" }
$tenant = Send-Billing Post '/api/v1/tenants' $admin @{
    name = 'Walkthrough'; slug = "walkthrough-$suffix"; timezone = 'UTC'; currency = 'USD'
}
$headers = @{
    Authorization = "Bearer $(New-LocalToken 'billing:tenant' $tenant.id)"
    'X-Tenant-ID' = $tenant.id
}

# Set this to a public HTTPS endpoint you control.
$receiverUrl = 'https://your-public-receiver.example/webhook'
$webhook = Send-Billing Post '/api/v1/webhooks' $headers @{
    url = $receiverUrl; events = @('DUNNING_STARTED'); maxAttempts = 8
}
# Configure the receiver in another terminal before continuing.
# The secret is shown only once; handle it as a secret.
Write-Host "Receiver signing secret: $($webhook.signingSecret)"
Read-Host 'Configure the receiver, then press Enter'

$plan = Send-Billing Post '/api/v1/plans' $headers @{
    name = 'Seats'; code = "SEATS-$($suffix.ToUpperInvariant())"; pricingModel = 'PER_SEAT'
    billingInterval = 'MONTHLY'; amountMinor = 2500; currency = 'USD'; trialDays = 0
}
$subscription = Send-Billing Post '/api/v1/subscriptions' $headers @{
    planId = $plan.id; quantity = 2; trialDays = 0; taxPercentage = 0
}
$changed = Send-Billing Patch "/api/v1/subscriptions/$($subscription.id)/quantity" $headers @{
    quantity = 3; immediateProration = $false
}
$payment = Send-Billing Post "/api/v1/invoices/$($subscription.invoiceId)/payment-attempts" $headers @{
    succeed = $false
}
$invoice = Send-Billing Get "/api/v1/invoices/$($subscription.invoiceId)" $headers $null
$current = Send-Billing Get "/api/v1/subscriptions/$($subscription.id)" $headers $null
$changed.quantity; $payment.status; $invoice.status; $current.status
```

The expected values are `3`, `FAILED`, `PAST_DUE`, and `PAST_DUE`. The failure starts dunning
and enqueues `dunning.started`. The webhook worker runs every five minutes by default. After it
runs, inspect `GET /api/v1/webhooks/deliveries` with `$headers` and verify that the receiver
accepted the signed `dunning.started` event. To start the receiver, use Node.js in another
terminal after registration and before continuing:

```powershell
$env:WEBHOOK_SIGNING_SECRET = '<signing secret shown above>'
node .\examples\webhook-receiver.js
```

The receiver logs accepted event names and responds with 204; invalid or stale signatures receive
401. Run `node --test .\examples\webhook-receiver.test.js` to exercise the receiver locally.
The timestamp check limits replay age but does not deduplicate events within that window; a real
consumer must implement durable deduplication. Dunning retries occur later, not immediately.
Do not use the test token helper or example receiver for production data.
