#requires -Version 7.4
param([Parameter(Mandatory=$true)][string]$PackageDirectory,[string]$AccountsPath,[switch]$Fresh)
$ErrorActionPreference='Stop'
$root=(Resolve-Path -LiteralPath $PackageDirectory).Path
$cfg=Get-Content -LiteralPath (Join-Path $root 'deploy/portable.json') -Raw | ConvertFrom-Json
if ($cfg.webHost -ne '127.0.0.1' -or $cfg.https) { throw 'This isolated acceptance script requires the loopback HTTP configuration.' }
$base="http://127.0.0.1:$($cfg.webPort)"
$passed=[Collections.Generic.List[string]]::new()
function Check([bool]$Condition,[string]$Name) { if (-not $Condition) { throw "FAIL: $Name" }; $passed.Add($Name); Write-Host "PASS: $Name" }
function Request([string]$Path,[string]$Method='GET',$Body=$null,[switch]$Token) {
    $args=@{Uri=$base+$Path;Method=$Method;SkipHttpErrorCheck=$true;TimeoutSec=35}
    if ($script:session) { $args.WebSession=$script:session }
    if ($Body) { $args.Body=($Body | ConvertTo-Json -Depth 8 -Compress); $args.ContentType='application/json; charset=utf-8' }
    if ($Token) { $csrf=Invoke-RestMethod "$base/api/auth/csrf" -WebSession $script:session; $args.Headers=@{$csrf.data.headerName=$csrf.data.token} }
    return Invoke-WebRequest @args
}
function Login([string]$Username,[string]$Password) {
    $script:session=[Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $response=Request '/api/auth/login' 'POST' @{username=$Username;password=$Password} -Token
    Check ($response.StatusCode -eq 200) "login $Username through gateway"
    return ($response.Content | ConvertFrom-Json).data
}
$script:session=$null
$page=Request '/student/term'
Check ($page.StatusCode -eq 200 -and $page.Content -match '<div id="app"') 'SPA deep link returns frontend entry'
Check (($page.Headers['Cache-Control'] -join ',') -match 'no-cache') 'HTML revalidation header'
$asset=[regex]::Match($page.Content,'src="(/assets/[^" ]+\.js)"').Groups[1].Value
Check ([bool]$asset) 'hashed JavaScript asset found'
$js=Request $asset
Check ($js.StatusCode -eq 200 -and ($js.Headers['Cache-Control'] -join ',') -match 'immutable') 'asset response and immutable cache header'
Check ((Request '/assets/nonexistent-stage5.js').StatusCode -eq 404) 'missing asset returns 404, not HTML'
Check (((Request '/api/health').Content | ConvertFrom-Json).data.status -eq 'UP') 'gateway backend health'
$guest=Request '/api/student/grades'
Check ($guest.StatusCode -eq 401 -and ($guest.Headers['Cache-Control'] -join ',') -match 'no-store') 'anonymous grade query denied and never cached'
$accounts=if ($Fresh) {
    $secret=Get-Content -LiteralPath (Join-Path $root '.runtime/portable-secrets.json') -Raw | ConvertFrom-Json
    @{admin=$cfg.administrator;adminPassword=$secret.bootstrapPassword}
} else { Get-Content -LiteralPath $AccountsPath -Raw | ConvertFrom-Json -AsHashtable }
$effective=@{}
$roles=if ($Fresh) { @('admin') } else { @('admin','teacher','student') }
foreach ($role in $roles) {
    $user=$accounts[$role]; $password=$accounts[$role+'Password']
    $identity=Login $user $password
    Check ($identity.role -eq $role.ToUpperInvariant()) "$role identity and session"
    $cookie=$script:session.Cookies.GetCookies([uri]$base) | Where-Object Name -eq 'JSESSIONID'
    Check ([bool]$cookie.HttpOnly) "$role HttpOnly session cookie"
    if ($Fresh) { Check ([bool]$identity.mustChangePassword) 'fresh administrator requires password change' }
    if ($identity.mustChangePassword) {
        $restricted=Request "/api/$role/$(if($role -eq 'student'){'grades'}elseif($role -eq 'teacher'){'offerings'}else{'users'})"
        Check ($restricted.StatusCode -eq 403 -and ($restricted.Content | ConvertFrom-Json).code -eq 'PASSWORD_CHANGE_REQUIRED') "$role first-login business restriction"
        $weak=Request '/api/auth/password' 'PUT' @{oldPassword=$password;newPassword='admin'} -Token
        Check ($weak.StatusCode -eq 400) "$role weak new password rejected"
        $space=Request '/api/auth/password' 'PUT' @{oldPassword=$password;newPassword='Strong9! Pass'} -Token
        Check ($space.StatusCode -eq 400) "$role whitespace password rejected"
        $newPassword='Verify8!'+[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(20))
        $changed=Request '/api/auth/password' 'PUT' @{oldPassword=$password;newPassword=$newPassword} -Token
        Check ($changed.StatusCode -eq 200 -and (Request '/api/auth/me').StatusCode -eq 401) "$role password change revokes session"
        $identity=Login $user $newPassword; $password=$newPassword
    }
    $effective[$role]=$user; $effective[$role+'Password']=$password
    Check (-not $identity.mustChangePassword) "$role business access enabled after password change"
    $paths=switch ($role) {
        admin { @('/api/admin/dashboard','/api/admin/students','/api/admin/teachers','/api/admin/classes','/api/admin/enrollments','/api/admin/grades','/api/admin/leaves') }
        teacher { @('/api/teacher/dashboard','/api/teacher/offerings','/api/teacher/enrollments','/api/teacher/leaves') }
        student { @('/api/student/grades','/api/student/insights','/api/student/enrollments','/api/student/leaves','/api/student/leaves/options') }
    }
    foreach ($path in $paths + @('/api/me/terms','/api/notifications')) { Check ((Request $path).StatusCode -eq 200) "$role authorized $path" }
    if ($role -ne 'admin') { Check ((Request '/api/admin/users').StatusCode -eq 403) "$role admin access denied" }
    Check ((Request '/api/auth/logout' 'POST').StatusCode -eq 403) "$role missing CSRF write denied"
    Check ((Request '/api/auth/logout' 'POST' $null -Token).StatusCode -eq 200 -and (Request '/api/auth/me').StatusCode -eq 401) "$role logout revokes session"
}
$effective | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $root '.runtime/verification-accounts.json') -Encoding utf8
@{executedAt=[DateTime]::UtcNow.ToString('o');baseUrl=$base;checks=$passed.Count;passed=@($passed)} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $root '.runtime/http-verification.json') -Encoding utf8
Write-Output "PASS: $($passed.Count) real HTTP acceptance checks. Browser interaction was not tested."
