# Smoke test for the avatar update (2026-11-29): login fields, the one-time notice, the avatar list,
# choosing an avatar, the gender answer, the System Administrator's 403, and the weekly chart.
# Run it while the server is running, AFTER db/migrations/2026-11-29_avatars.sql and db/avatar_catalog.sql.
# It talks to your REAL database. Whatever it changes it puts back at the end:
# - Andrea's and the staff member's avatars are put back; Andrea's gender too if she had answered
#   (an unanswered one cannot be emptied through the app: you choose what it stays as);
# - logging in sends each account its one-time "choose your avatar" notice (that is the feature).
# It asks for the passwords of 25-09041 (student), a facilitator or adviser (ADM-001 unless you pass
# -StaffId) and ADM-002 (system administrator).
#   powershell -ExecutionPolicy Bypass -File scripts\smoke-avatars.ps1
#   powershell -ExecutionPolicy Bypass -File scripts\smoke-avatars.ps1 -StaffId ADM-004   (another staff account)
param([string]$Base = "http://localhost:8080", [string]$StaffId = "ADM-001")

function Read-Plain([string]$label) {
    $s = Read-Host $label -AsSecureString
    $p = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($p) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($p) }
}

# The whole login answer (token + user with avatarEnabled, avatarId, gender).
# Stops the script with a readable message when the login is refused.
function Login([string]$id, [string]$pw) {
    $body = @{ userId = $id; password = $pw } | ConvertTo-Json
    try {
        $r = Invoke-RestMethod -Method Post -Uri "$Base/api/auth/login" -ContentType "application/json" -Body $body
        return $r
    } catch {
        $status = $null
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode }
        $detail = $_.ErrorDetails.Message
        Write-Host ""
        Write-Host "Login as $id failed (HTTP $status) $detail" -ForegroundColor Red
        if ($status -eq 401) { Write-Host "Wrong password, or no account with that ID in the database." -ForegroundColor Yellow }
        if ($status -eq 429) { Write-Host "Too many attempts: wait for the lockout to end, then try again." -ForegroundColor Yellow }
        exit 1
    }
}

# Returns the response, or $null after printing the HTTP status and error body (yellow).
function Call([string]$method, [string]$path, [string]$token, $body = $null) {
    $headers = @{ Authorization = "Bearer $token" }
    try {
        if ($null -ne $body) {
            $json = $body | ConvertTo-Json -Depth 6
            $r = Invoke-RestMethod -Method $method -Uri "$Base$path" -Headers $headers -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($json))
            return $r
        }
        # Windows PowerShell 5.1 hands a JSON list back as ONE object; assigning it and returning the
        # variable unwraps it, so an empty list really is empty and @(...).Count is right.
        $r = Invoke-RestMethod -Method $method -Uri "$Base$path" -Headers $headers
        return $r
    } catch {
        $resp = $_.Exception.Response
        # ErrorDetails holds the body PowerShell already read; the stream is only a fallback.
        $text = ""
        if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $text = $_.ErrorDetails.Message }
        elseif ($resp) { try { $text = (New-Object IO.StreamReader($resp.GetResponseStream())).ReadToEnd() } catch { } }
        Write-Host "   HTTP $([int]$resp.StatusCode): $text" -ForegroundColor Yellow
        return $null
    }
}

function Step([string]$text) { Write-Host ""; Write-Host "== $text" -ForegroundColor Cyan }

function Show-User($login) {
    $u = $login.user
    "{0} ({1}) avatarEnabled={2} avatarId={3} gender={4}" -f $u.displayName, $u.role, $u.avatarEnabled,
        $(if ($u.avatarId) { $u.avatarId } else { "(neutral default)" }), $(if ($u.gender) { $u.gender } else { "(not answered)" })
}

$studentLogin = Login "25-09041" (Read-Plain "Andrea (25-09041) password")
$adviserLogin = Login $StaffId   (Read-Plain "Facilitator or adviser ($StaffId) password")
$adminLogin   = Login "ADM-002"  (Read-Plain "Charles (ADM-002) password")
$student = $studentLogin.token; $adviser = $adviserLogin.token; $admin = $adminLogin.token

Step "Login answers"
Show-User $studentLogin
Show-User $adviserLogin
Show-User $adminLogin
"(expect avatarEnabled=False for the System Administrator only)"

Step "One-time notice (expect exactly 1 AVATAR notification each; the System Administrator gets none)"
$sn = Call GET "/api/student/notifications" $student
"student AVATAR notices: $(@(@($sn.items) | Where-Object { $_.type -eq 'AVATAR' }).Count)  $(@(@($sn.items) | Where-Object { $_.type -eq 'AVATAR' } | Select-Object -First 1).message)"
$an = Call GET "/api/admin/notifications" $adviser
"$StaffId AVATAR notices: $(@(@($an.items) | Where-Object { $_.type -eq 'AVATAR' }).Count)"
"logging Andrea in again must not add another:"
$null = Login "25-09041" (Read-Plain "Andrea (25-09041) password again")
$sn = Call GET "/api/student/notifications" $student
"student AVATAR notices now: $(@(@($sn.items) | Where-Object { $_.type -eq 'AVATAR' }).Count)"

Step "Avatar list (own gender group first)"
$cat = Call GET "/api/student/avatars" $student
$beforeAvatar = $cat.avatarId; $beforeGender = $cat.gender
"current: avatar=$beforeAvatar gender=$beforeGender"
@($cat.avatars) | ForEach-Object { "  {0,-12} {1,-8} {2}" -f $_.avatarId, $_.group, $_.label }
if (@($cat.avatars).Count -eq 0) { Write-Host "   The list is empty: run db/avatar_catalog.sql" -ForegroundColor Yellow }

Step "Choose and reset"
$pick = @($cat.avatars | Where-Object { $_.avatarId -ne $beforeAvatar }) | Select-Object -First 1
if ($pick) {
    $r = Call PUT "/api/student/profile/avatar" $student @{ avatarId = $pick.avatarId }
    "chose $($pick.avatarId): now $($r.avatarId)"
    $peers = Call GET "/api/student/peers" $student
    "peer cards carry avatarId: " + ((@($peers.matches) + @($peers.connected) | Select-Object -First 3 | ForEach-Object { "$($_.displayName)=$($_.avatarId)" }) -join ", ")
}
$r = Call PUT "/api/student/profile/avatar" $student @{ avatarId = $null }
"null = neutral default: now '$($r.avatarId)' (expect empty)"
"unknown avatar (expect 400 'Choose an avatar from the list.'):"
Call PUT "/api/student/profile/avatar" $student @{ avatarId = "does-not-exist" } | Out-Null
"wrong gender value (expect 400 'Choose Male, Female or Prefer not to say.'):"
Call PUT "/api/student/profile/gender" $student @{ gender = "male" } | Out-Null

Step "Gender orders the list"
foreach ($g in @("MALE", "FEMALE")) {
    $r = Call PUT "/api/student/profile/gender" $student @{ gender = $g }
    "$g -> first: $(@($r.avatars)[0].avatarId) ($(@($r.avatars)[0].group)), total $(@($r.avatars).Count)"
}

Step "Staff ($StaffId) can choose too"
$acat = Call GET "/api/admin/avatars" $adviser
$adviserBefore = $acat.avatarId
$first = @($acat.avatars) | Select-Object -First 1
if ($first) { "$StaffId chose $((Call PUT '/api/admin/profile/avatar' $adviser @{ avatarId = $first.avatarId }).avatarId)" }
$ap = Call GET "/api/admin/profile" $adviser
"admin profile: avatarEnabled=$($ap.avatarEnabled) avatarId=$($ap.avatarId)"

Step "System Administrator (expect 403 three times, avatarEnabled False)"
Call GET "/api/admin/avatars" $admin | Out-Null
Call PUT "/api/admin/profile/avatar" $admin @{ avatarId = $first.avatarId } | Out-Null
Call PUT "/api/admin/profile/gender" $admin @{ gender = "MALE" } | Out-Null
"admin profile avatarEnabled: $((Call GET '/api/admin/profile' $admin).avatarEnabled)"

Step "ST-01 weekly chart"
$d = Call GET "/api/student/dashboard" $student
@($d.week) | ForEach-Object { "  {0} {1}  points={2,-4} orgs={3} messages={4} peers={5}" -f $_.day, $_.date, $(if ($null -eq $_.points) { "-" } else { $_.points }), $_.organizations, $_.messages, $_.peers }
"week total: $($d.weekPoints)   score: $($d.stats.score)"

Step "Putting things back"
$null = Call PUT "/api/student/profile/avatar" $student @{ avatarId = $beforeAvatar }
if ($beforeGender) {
    $null = Call PUT "/api/student/profile/gender" $student @{ gender = $beforeGender }
} else {
    $a = Read-Host "Andrea had not answered the gender question. Leave it as PREFER_NOT_TO_SAY? (y/N; N keeps FEMALE)"
    if ($a -eq "y") { $null = Call PUT "/api/student/profile/gender" $student @{ gender = "PREFER_NOT_TO_SAY" } }
}
$null = Call PUT "/api/admin/profile/avatar" $adviser @{ avatarId = $adviserBefore }
$c = Call GET "/api/student/avatars" $student
"Andrea now: avatar=$($c.avatarId) gender=$($c.gender)"
Write-Host ""; Write-Host "Done." -ForegroundColor Green
