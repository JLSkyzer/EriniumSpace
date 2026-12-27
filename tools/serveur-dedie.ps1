<#
Un vrai serveur dédié Forge 1.20.1 avec les jars construits (moteur, exemple) et AxionEngine, sans client : monde de surface
créé à la demande, modifié, sauvegardé, arrêt BRUTAL pendant une pose, redémarrage, relecture.

À lancer sur le mini PC, depuis le dossier du projet, par le lanceur commun (skill lancer-minecraft, -Build non, -Sensible
non sauf mesure) :
  powershell -NoProfile -ExecutionPolicy Bypass -File tools\serveur-dedie.ps1
Prérequis : `gradlew build` fait (jars dans space-mod\build\libs et space-example\build\libs) ; une installation de serveur
Forge 1.20.1-47.4.23 dont on copie `libraries` (lecture seule, ici celle d'EriPerf) et le `eula.txt` déjà accepté par le
propriétaire de la machine (ce script n'accepte rien lui-même).

Il écrit tout dans -Dir (hors du dépôt), imprime un résumé « PASS / FAIL » par vérification et rend 0 si tout passe.
Il n'arrête que ses propres processus (l'arbre de son cmd), repérés par leur identifiant.
#>
param(
    [string]$Dir = 'C:\srv\qa-transient\ModSpatial-QA-lot3-r1',
    [string]$ForgeSource = 'C:\srv\eriperf-essais\serveur\forge',
    [string]$Project = (Get-Location).Path,
    [int]$Port = 25612
)
$ErrorActionPreference = 'Stop'
$forgeVersion = '1.20.1-47.4.23'
$results = New-Object System.Collections.ArrayList
$log = Join-Path $Dir 'logs\latest.log'

function Check([string]$name, [bool]$ok, [string]$detail) {
    $line = $(if ($ok) { 'PASS' } else { 'FAIL' }) + ' ' + $name + $(if ($detail) { ' : ' + $detail } else { '' })
    [void]$results.Add($line)
    Write-Host $line
}

function Log-Lines() { if (Test-Path $log) { @(Get-Content -LiteralPath $log -Encoding UTF8) } else { @() } }

function Start-Server() {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = 'cmd.exe'
    $psi.Arguments = "/c java @user_jvm_args.txt @libraries/net/minecraftforge/forge/$forgeVersion/win_args.txt nogui > server.out 2>&1"
    $psi.WorkingDirectory = $Dir
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $psi.CreateNoWindow = $true
    $p = [System.Diagnostics.Process]::Start($psi)
    return $p
}

function Send($p, [string]$text) {
    # Sans BOM : un BOM devant « stop » laisse un serveur zombie (BDC).
    $bytes = (New-Object System.Text.UTF8Encoding($false)).GetBytes($text + "`n")
    $p.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
    $p.StandardInput.BaseStream.Flush()
}

# Envoie une commande et rend les lignes nouvelles du journal après {wait} secondes (ou dès qu'une ligne répond au motif).
function Say($p, [string]$command, [string]$until = '', [int]$wait = 4, [int]$max = 90) {
    $before = (Log-Lines).Count
    Send $p $command
    $deadline = (Get-Date).AddSeconds($max)
    Start-Sleep -Seconds $wait
    while ($true) {
        $new = @((Log-Lines) | Select-Object -Skip $before)
        if ($until -eq '' -or ($new | Where-Object { $_ -match $until }).Count -gt 0 -or (Get-Date) -gt $deadline) { break }
        Start-Sleep -Seconds 1
    }
    Write-Host "> $command"
    $new | Where-Object { $_ -notmatch 'bodies loaded|surface: generable' } | ForEach-Object { Write-Host ('    ' + $_) }
    return ,$new
}

function Wait-Done($p, [int]$max = 420) {
    $deadline = (Get-Date).AddSeconds($max)
    while ((Get-Date) -lt $deadline) {
        if ($p.HasExited) { return $false }
        if ((Log-Lines | Where-Object { $_ -match 'Done \(' }).Count -gt 0) { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Stop-Tree($p) {
    if (-not $p.HasExited) { & taskkill.exe /F /T /PID $p.Id | Out-Null }
}

# 1. La maison : libraries copiées (lecture seule de la source), jars construits, AxionEngine du pin.
$fresh = -not (Test-Path (Join-Path $Dir 'libraries'))
New-Item -ItemType Directory -Force $Dir | Out-Null
if ($fresh) {
    & robocopy.exe (Join-Path $ForgeSource 'libraries') (Join-Path $Dir 'libraries') /E /NFL /NDL /NJH /NJS /NP | Out-Null
    Copy-Item (Join-Path $ForgeSource 'eula.txt') (Join-Path $Dir 'eula.txt')
}
Set-Content -LiteralPath (Join-Path $Dir 'user_jvm_args.txt') -Value @('-Xms1G', '-Xmx3G') -Encoding ASCII
Set-Content -LiteralPath (Join-Path $Dir 'server.properties') -Encoding ASCII -Value @(
    'online-mode=false', 'level-name=world', 'level-seed=1234', "server-port=$Port", 'server-ip=127.0.0.1',
    'gamemode=creative', 'spawn-protection=0', 'view-distance=6', 'simulation-distance=6', 'enable-status=false',
    'max-tick-time=-1', 'motd=erinium-space-qa')
$mods = Join-Path $Dir 'mods'
Remove-Item -LiteralPath $mods -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $mods | Out-Null
foreach ($folder in 'space-mod', 'space-example') {
    $jar = Get-ChildItem (Join-Path $Project "$folder\build\libs") -Filter '*.jar' |
        Where-Object { $_.Name -notmatch 'sources|javadoc|dev|slim' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    Copy-Item $jar.FullName $mods
    Write-Host ("jar : " + $jar.Name + ' ' + $jar.Length + ' octets, ' + $jar.LastWriteTime)
}
$axionVersion = ((Get-Content (Join-Path $Project 'gradle.properties') | Where-Object { $_ -match '^axion_version=' }) -split '=')[1].Trim()
$axionRoot = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1\dev.axion\axion'
$axion = Get-ChildItem $axionRoot -Recurse -Filter "axion-$axionVersion.jar" | Select-Object -First 1
Copy-Item $axion.FullName $mods
Write-Host ('jar : ' + $axion.Name + ' ' + $axion.Length + ' octets')
# L'exemple n'engendre rien sans un réglage : on nomme son générateur (le fichier des réglages d'un monde neuf est copié d'ici).
$defaults = Join-Path $Dir 'defaultconfigs'
New-Item -ItemType Directory -Force $defaults | Out-Null
Set-Content -LiteralPath (Join-Path $defaults 'eriniumspace-server.toml') -Encoding ASCII -Value @('[procedural]', "`tgenerator = ""eriniumspace_example:stars""")
Remove-Item -LiteralPath (Join-Path $Dir 'world') -Recurse -Force -ErrorAction SilentlyContinue
Remove-Item -LiteralPath (Join-Path $Dir 'logs') -Recurse -Force -ErrorAction SilentlyContinue

# 2. Première partie : monde neuf.
$t0 = Get-Date
$p = Start-Server
$started = Wait-Done $p
Check 'le serveur dédié démarre (jars construits, AxionEngine)' $started ("{0:N0} s" -f ((Get-Date) - $t0).TotalSeconds)
if (-not $started) { Stop-Tree $p; Write-Output ((Get-Content (Join-Path $Dir 'server.out') -Tail 40) -join "`n"); exit 1 }
[void](Say $p 'space stats')
[void](Say $p 'space check')
[void](Say $p 'space procedural realize 0 0 0 2' 'cell\(s\) realized|Refused' 4 30)
$surfaces = Say $p 'space surface' '' 3
$generable = @($surfaces | Where-Object { $_ -match '(\S+) (\S+): generable' })
Check 'une planète engendrée attend son monde (état generable)' ($generable.Count -gt 0) ("{0} surface(s)" -f $generable.Count)
$body = ''; $surface = ''; $world = ''
if ($generable.Count -gt 0) {
    $m = [regex]::Match($generable[0], '(\S+) (\S+): generable')
    $body = $m.Groups[1].Value; $surface = $m.Groups[2].Value
    $t1 = Get-Date
    $made = Say $p "space surface prepare $body $surface" ' is \S+' 2 60
    $line = @($made | Where-Object { $_ -match ' is (\S+)$' })
    if ($line.Count -gt 0) { $world = [regex]::Match($line[0], ' is (\S+)\s*$').Groups[1].Value }
    Check 'le monde de la planète est créé à la demande' ($world -ne '') ("$world, ~{0:N1} s" -f ((Get-Date) - $t1).TotalSeconds)
}
if ($world -ne '') {
    [void](Say $p "execute in $world run forceload add 0 0" '' 5)
    [void](Say $p "execute in $world run setblock 0 100 0 minecraft:gold_block" '' 2)
    [void](Say $p "execute in $world run forceload remove 0 0" '' 2)
}
[void](Say $p 'save-all flush' 'Saved the game' 3 60)
# Une plate-forme capturée, puis posée très lentement ; le serveur est tué en pleine pose.
[void](Say $p 'forceload add 0 0 48 48' '' 4)
Start-Sleep -Seconds 6
[void](Say $p 'fill 0 90 0 6 90 6 minecraft:quartz_block' '' 3)
[void](Say $p 'space base capture pad 0 90 0 6 90 6' 'Captured|failed' 2 30)
[void](Say $p 'space base place pad 40 90 40 2' '' 3)
# On attend que la pose ait écrit son premier bloc : sinon l'arrêt ne prouverait rien du retour arrière.
$wrote = $false
for ($i = 0; $i -lt 20 -and -not $wrote; $i++) {
    $probe = Say $p 'execute if block 40 90 40 minecraft:quartz_block' '' 1
    $wrote = @($probe | Where-Object { $_ -match 'Test passed' }).Count -gt 0
}
Check 'la pose avait déjà écrit un bloc quand le serveur est tué' $wrote ''
Stop-Tree $p
Start-Sleep -Seconds 3
Check 'le serveur est arrêté brutalement pendant une pose' ($p.HasExited) 'taskkill /F /T de son arbre'
$killedLog = Log-Lines

# 3. Seconde partie : même monde, redémarrage (le journal de la première est mis de côté, pour ne lire que le neuf).
Move-Item -LiteralPath $log -Destination (Join-Path $Dir 'logs\partie1.log') -Force
$t2 = Get-Date
$p2 = Start-Server
$restarted = Wait-Done $p2
Check 'le serveur redémarre sur le monde laissé par l''arrêt brutal' $restarted ("{0:N0} s" -f ((Get-Date) - $t2).TotalSeconds)
if ($restarted) {
    $log2 = Log-Lines
    $recovery = @($log2 | Where-Object { $_ -match 'nterrupted|undo|undone|rolled back|Recovery|recover' -and $_ -notmatch 'AXION' })
    Write-Output ('lignes de reprise : ' + $recovery.Count)
    $recovery | Select-Object -First 8 | ForEach-Object { Write-Output ('    ' + $_) }
    [void](Say $p2 'forceload add 0 0 48 48' '' 4)
    Start-Sleep -Seconds 4
    [void](Say $p2 'space structure jobs')
    $zone = Say $p2 'execute if block 40 90 40 minecraft:quartz_block' '' 3
    $origin = Say $p2 'execute if block 0 90 0 minecraft:quartz_block' '' 3
    Check 'la plate-forme source est toujours là' (@($origin | Where-Object { $_ -match 'Test passed' }).Count -gt 0) ($origin -join ' ')
    Check 'la pose interrompue a été défaite (aucun bloc posé à l''origine)' (@($zone | Where-Object { $_ -match 'Test failed' }).Count -gt 0) ($zone -join ' ')
    $jobs = @(Log-Lines | Where-Object { $_ -match 'tructure' })
    Write-Host ('lignes « structure » du journal : ' + $jobs.Count)
    $jobs | Select-Object -First 6 | ForEach-Object { Write-Host ('    ' + $_) }
    $states = Say $p2 'space surface' '' 3
    Write-Output 'état des surfaces après redémarrage : voir ci-dessus'
    if ($world -ne '') {
        $again = Say $p2 "space surface prepare $body $surface" ' is \S+' 2 60
        Check 'le monde de la planète se rouvre après le redémarrage' (@($again | Where-Object { $_ -match ' is ' + [regex]::Escape($world) }).Count -gt 0) ($again -join ' ')
        [void](Say $p2 "execute in $world run forceload add 0 0" '' 5)
        $gold = Say $p2 "execute in $world if block 0 100 0 minecraft:gold_block" '' 3
        Check 'le bloc posé avant l''arrêt est toujours là' (@($gold | Where-Object { $_ -match 'Test passed' }).Count -gt 0) ($gold -join ' ')
    }
    $check = Say $p2 'space check' '' 3
    Check '/space check après redémarrage' (@($check | Where-Object { $_ -match 'problem|error' -and $_ -notmatch 'no problem|0 problem' }).Count -eq 0) ($check -join ' ')
    Send $p2 'stop'
    $exited = $p2.WaitForExit(90000)
    Check 'arrêt propre par la commande stop' $exited ''
} else {
    Stop-Tree $p2
}
$errors = @((Log-Lines) | Where-Object { $_ -match '/(ERROR|FATAL)\]|Exception' })
Write-Output ("lignes d'erreur dans le journal de la seconde partie : " + $errors.Count)
$errors | Select-Object -First 15 | ForEach-Object { Write-Output ('    ' + $_) }
Copy-Item $log (Join-Path $Dir 'latest-partie2.log') -ErrorAction SilentlyContinue
Write-Output '--- résumé ---'
$results | ForEach-Object { Write-Output $_ }
if (($results | Where-Object { $_ -like 'FAIL*' }).Count -gt 0) { exit 1 } else { exit 0 }
