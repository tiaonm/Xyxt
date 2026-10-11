. "$PSScriptRoot\Common.ps1"
$secrets = Read-LocalSecrets
$baseUrl = 'http://127.0.0.1:8080'
$health = Invoke-RestMethod "$baseUrl/api/health"
if ($health.data.status -ne 'UP') { throw 'Health check failed.' }
$csrfResponse = Invoke-WebRequest "$baseUrl/api/auth/csrf" -SessionVariable browserSession
$csrf = ($csrfResponse.Content | ConvertFrom-Json).data
$cookies = $csrfResponse.Headers['Set-Cookie'] -join ';'
if ($cookies -notmatch 'HttpOnly' -or $cookies -notmatch 'SameSite=Lax') { throw 'Session cookie flags are missing.' }
$credentials = @{ username='admin'; password=$secrets.bootstrapPassword } | ConvertTo-Json
$login = Invoke-RestMethod "$baseUrl/api/auth/login" -Method Post -WebSession $browserSession -ContentType 'application/json' -Headers @{ $csrf.headerName=$csrf.token } -Body $credentials
if ($login.data.role -ne 'ADMIN') { throw 'Login identity mismatch.' }
$me = Invoke-RestMethod "$baseUrl/api/auth/me" -WebSession $browserSession
if ($me.data.username -ne 'admin') { throw 'Session persistence failed.' }
if ($me.data.mustChangePassword) {
    $restricted = Invoke-WebRequest "$baseUrl/api/admin/users" -WebSession $browserSession -SkipHttpErrorCheck
    if ($restricted.StatusCode -ne 403 -or ($restricted.Content | ConvertFrom-Json).code -ne 'PASSWORD_CHANGE_REQUIRED') { throw 'First-login password restriction failed.' }
}
$csrf = (Invoke-RestMethod "$baseUrl/api/auth/csrf" -WebSession $browserSession).data
Invoke-RestMethod "$baseUrl/api/auth/logout" -Method Post -WebSession $browserSession -Headers @{ $csrf.headerName=$csrf.token } | Out-Null
$anonymous = Invoke-WebRequest "$baseUrl/api/auth/me" -WebSession $browserSession -SkipHttpErrorCheck
if ($anonymous.StatusCode -ne 401) { throw 'Logout failed to revoke the session.' }
Write-Output 'PASS: health, HttpOnly/SameSite cookies, JSON login, session identity, first-login restriction and logout.'
