# PowerShell 7. Creates two synthetic accounts and removes its test listing on success.
param([string]$Base = 'http://localhost:8080')
$ErrorActionPreference = 'Stop'
if ($Base -notmatch '^https://[a-zA-Z0-9.-]+$|^http://(localhost|127\.0\.0\.1):\d+$') { throw 'Use an HTTPS origin or a local test server.' }
function New-FolioStudent {
    $s = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $credentials = @{username='test_'+[guid]::NewGuid().ToString('N').Substring(0,12);password=[guid]::NewGuid().ToString('N')}
    $csrf = (Invoke-RestMethod "$Base/api/session" -WebSession $s).csrf
    $opts = @{WebSession=$s; Headers=@{'X-CSRF-TOKEN'=$csrf}; Method='POST'}
    Invoke-RestMethod "$Base/api/register" @opts -ContentType 'application/json' -Body ($credentials|ConvertTo-Json) | Out-Null
    Invoke-RestMethod "$Base/api/login" @opts -Body $credentials | Out-Null
    $session = Invoke-RestMethod "$Base/api/session" -WebSession $s
    if ($session.handle -ne $credentials.username) { throw 'Login failed' }
    return @{WebSession=$s;Headers=@{'X-CSRF-TOKEN'=$session.csrf};ContentType='application/json'}
}
$owner = New-FolioStudent
$reader = New-FolioStudent
$book = @{title='API verification copy';author='Folio test';quality='Good';subject='Computing';details='Temporary automated check'} | ConvertTo-Json
Invoke-RestMethod "$Base/api/books" @owner -Method Post -Body $book | Out-Null
$id = (Invoke-RestMethod "$Base/api/desk" @owner).books[0].id
if (!$id) { throw 'No book created' }
Invoke-RestMethod "$Base/api/books/$id/requests" @reader -Method Post -Body '{"message":"Test request"}' | Out-Null
$request = (Invoke-RestMethod "$Base/api/desk" @owner).requests[0].id
Invoke-RestMethod "$Base/api/requests/$request" @owner -Method Patch -Body '{"action":"accept","pickup":"Test library"}' | Out-Null
if ((Invoke-RestMethod "$Base/api/desk" @reader).requests[0].pickup -ne 'Test library') { throw 'Pickup missing' }
if ((Invoke-RestMethod "$Base/api/books").id -contains $id) { throw 'Reserved copy still visible' }
Invoke-RestMethod "$Base/api/requests/$request" @reader -Method Patch -Body '{"action":"cancel"}' | Out-Null
if ((Invoke-RestMethod "$Base/api/books").id -notcontains $id) { throw 'Cancelled copy missing' }
Invoke-RestMethod "$Base/api/books/$id" @owner -Method Delete | Out-Null
if ((Invoke-RestMethod "$Base/api/books").id -contains $id) { throw 'Deletion failed' }
Write-Output 'Passed registration, login, listing, request, acceptance, pickup, cancellation and deletion.'
