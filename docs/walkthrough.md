# Billing walkthrough

Start PostgreSQL as described in the README. For this walkthrough only, set `JWT_SECRET` to a
Base64-encoded random key of at least 32 bytes, keep `JWT_ISSUER` and `JWT_AUDIENCE` set, and start
the application with the `local` Spring profile
(`.\gradlew.bat bootRun --args='--spring.profiles.active=local'` in PowerShell, or
`./gradlew bootRun --args='--spring.profiles.active=local'` in Bash). This example uses locally
signed HS256 tokens and simulated payments; it is not a production authentication setup. The
default profile validates RS256 tokens against the configured issuer's JWKS.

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

## Bash

With `JWT_SECRET`, `JWT_ISSUER` and `JWT_AUDIENCE` set as when starting the application, and
`curl`, `jq`, and OpenSSL installed:

```bash
b64url() {
  openssl base64 -A | tr '+/' '-_' | tr -d '='
}

new_local_token() {
  local scope="$1" tenant_id="$2" header payload token_input secret_hex signature
  header=$(printf '%s' '{"alg":"HS256","typ":"JWT"}' | b64url)
  payload=$(jq -cn \
    --arg iss "$JWT_ISSUER" --arg aud "$JWT_AUDIENCE" \
    --arg scope "$scope" --arg tenant "$tenant_id" \
    --argjson exp "$(( $(date +%s) + 1800 ))" \
    '{sub:"walkthrough",iss:$iss,aud:$aud,exp:$exp,scope:$scope}
     + (if $tenant == "" then {} else {tenant_id:$tenant} end)')
  payload=$(printf '%s' "$payload" | b64url)
  token_input="$header.$payload"
  secret_hex=$(printf '%s' "$JWT_SECRET" | base64 --decode | od -An -vtx1 | tr -d ' \n')
  signature=$(printf '%s' "$token_input" |
    openssl dgst -sha256 -mac HMAC -macopt "hexkey:$secret_hex" -binary | b64url)
  printf '%s.%s' "$token_input" "$signature"
}

api() {
  local method="$1" path="$2" body="${3:-}"
  local args=(-fsS -X "$method" "http://localhost:8080$path"
    -H "Authorization: Bearer $AUTH_TOKEN")
  if [[ -n "${TENANT_ID:-}" ]]; then
    args+=(-H "X-Tenant-ID: $TENANT_ID")
  fi
  if [[ -n "$body" ]]; then
    args+=(-H 'Content-Type: application/json' --data "$body")
  fi
  curl "${args[@]}"
}

suffix=$(openssl rand -hex 4)
AUTH_TOKEN=$(new_local_token 'billing:admin' '')
tenant_body=$(jq -cn --arg slug "walkthrough-$suffix" \
  '{name:"Walkthrough",slug:$slug,timezone:"UTC",currency:"USD"}')
tenant=$(api POST '/api/v1/tenants' "$tenant_body")
TENANT_ID=$(printf '%s' "$tenant" | jq -r '.id')
AUTH_TOKEN=$(new_local_token 'billing:tenant' "$TENANT_ID")

# Set this to a public HTTPS endpoint you control.
receiver_url='https://your-public-receiver.example/webhook'
webhook_body=$(jq -cn --arg url "$receiver_url" \
  '{url:$url,events:["DUNNING_STARTED"],maxAttempts:8}')
webhook=$(api POST '/api/v1/webhooks' "$webhook_body")
printf 'Receiver signing secret: %s\n' "$(printf '%s' "$webhook" | jq -r '.signingSecret')"
read -r -p 'Configure the receiver, then press Enter '

plan_body=$(jq -cn --arg code "SEATS-${suffix^^}" \
  '{name:"Seats",code:$code,pricingModel:"PER_SEAT",billingInterval:"MONTHLY",
    amountMinor:2500,currency:"USD",trialDays:0}')
plan=$(api POST '/api/v1/plans' "$plan_body")
plan_id=$(printf '%s' "$plan" | jq -r '.id')
subscription_body=$(jq -cn --arg plan_id "$plan_id" \
  '{planId:$plan_id,quantity:2,trialDays:0,taxPercentage:0}')
subscription=$(api POST '/api/v1/subscriptions' "$subscription_body")
subscription_id=$(printf '%s' "$subscription" | jq -r '.id')
invoice_id=$(printf '%s' "$subscription" | jq -r '.invoiceId')
quantity_body='{"quantity":3,"immediateProration":false}'
changed=$(api PATCH "/api/v1/subscriptions/$subscription_id/quantity" "$quantity_body")
payment=$(api POST "/api/v1/invoices/$invoice_id/payment-attempts" '{"succeed":false}')
invoice=$(api GET "/api/v1/invoices/$invoice_id")
current=$(api GET "/api/v1/subscriptions/$subscription_id")
printf 'quantity=%s payment=%s invoice=%s subscription=%s\n' \
  "$(printf '%s' "$changed" | jq -r '.quantity')" \
  "$(printf '%s' "$payment" | jq -r '.status')" \
  "$(printf '%s' "$invoice" | jq -r '.status')" \
  "$(printf '%s' "$current" | jq -r '.status')"
```

The expected values are `3`, `FAILED`, `PAST_DUE`, and `PAST_DUE`. The failure starts dunning
and enqueues `dunning.started`. The webhook worker runs every five minutes by default. After it
runs, inspect `GET /api/v1/webhooks/deliveries` with the same tenant headers and verify that the
receiver accepted the signed `dunning.started` event. Start the receiver in another Bash terminal
after registration and before continuing:

```bash
export WEBHOOK_SIGNING_SECRET='<signing secret shown above>'
node examples/webhook-receiver.js
```
