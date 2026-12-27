<#
Un vrai serveur dédié Forge 1.20.1 avec les jars construits (moteur, exemple) et AxionEngine, sans client : monde de surface
créé à la demande, modifié, sauvegardé, arrêt BRUTAL pendant deux poses (une pose de `/space base place` et la construction d'un
astéroïde par `Sites`, le chemin « Pending »), redémarrage, relecture.

À lancer sur le mini PC, depuis le dossier du projet, par le lanceur commun (skill lancer-minecraft, -Build non, -Sensible
non sauf mesure) :
  powershell -NoProfile -ExecutionPolicy Bypass -File tools\serveur-dedie.ps1 [-AcceptEula]
Prérequis : `gradlew build` fait (jars dans space-mod\build\libs et space-example\build\libs) ; une installation de serveur
Forge 1.20.1-47.4.23 dont on copie `libraries` (lecture seule : rien n'y est écrit ni supprimé, ici celle d'EriPerf).

Le contrat d'utilisation de Minecraft (EULA) n'est jamais accepté par ce script de lui-même, ni copié d'un autre projet :
`-AcceptEula` est l'acceptation EXPLICITE de la personne qui lance le script (https://aka.ms/MinecraftEULA), écrite dans -Dir
seulement. Sans `-AcceptEula`, il faut qu'un `eula.txt` avec `eula=true` y soit déjà (écrit par cette personne) ; sinon le
script s'arrête avant de toucher à quoi que ce soit.

Il écrit tout dans -Dir, qui doit être `C:\srv\qa-transient\ModSpatial-QA-*` (il y supprime `mods`, `world` et `logs` ; tout
autre dossier est refusé avant le moindre effacement). Il imprime un résumé « PASS / FAIL » par vérification et rend 0 si tout
passe. Il n'arrête que ses propres processus (l'arbre de son cmd, repérés par leur identifiant), même si une vérification
plante en route (`finally`).

Ce que chaque vérification peut démontrer (une qui ne peut pas échouer ne prouve rien) :
 - « la pose a écrit un bloc avant l'arrêt » : le bloc existe ET le monde est sauvegardé juste avant `taskkill`, de sorte qu'il
   resterait sur le disque si rien ne le défaisait ;
 - « le moteur a défait les poses interrompues » : la ligne du journal « that a stop had interrupted is undone » (une par
   travail) est la PREUVE ; l'absence du bloc n'en est que la conséquence ;
 - « le lieu interrompu se rebâtit » : à la visite suivante, `space site build` journalise « the site … is built » ;
 - « /space check » : sa ligne « Space data: no problem found » doit être là (une sortie vide ne passe pas).
#>
param(
    [string]$Dir = 'C:\srv\qa-transient\ModSpatial-QA-lot3-r1',
    [string]$ForgeSource = 'C:\srv\eriperf-essais\serveur\forge',
    [string]$Project = (Get-Location).Path,
    [int]$Port = 25612,
    [switch]$AcceptEula
)
$ErrorActionPreference = 'Stop'
# Rien ne s'efface hors d'un dossier d'essai à ce nom : ni le dépôt, ni la source des libraries, ni un autre projet.
$qaRoot = 'C:\srv\qa-transient'
$Dir = [System.IO.Path]::GetFullPath($Dir).TrimEnd('\')
if ((Split-Path $Dir -Parent) -ne $qaRoot -or (Split-Path $Dir -Leaf) -notlike 'ModSpatial-QA-*') {
    throw "-Dir doit être un dossier $qaRoot\ModSpatial-QA-* (reçu : $Dir) : le script y supprime mods, world et logs."
}
if ($Dir -eq [System.IO.Path]::GetFullPath($ForgeSource).TrimEnd('\')) { throw '-Dir ne peut pas être la source des libraries.' }
$eula = Join-Path $Dir 'eula.txt'
if (-not $AcceptEula) {
    if (-not ((Test-Path -LiteralPath $eula) -and ((Get-Content -LiteralPath $eula) -match '^\s*eula\s*=\s*true\s*$'))) {
        throw "Le contrat d'utilisation de Minecraft n'est pas accepté dans $Dir : relancer avec -AcceptEula si vous l'acceptez (https://aka.ms/MinecraftEULA)."
    }
}
$forgeVersion = '1.20.1-47.4.23'
$results = New-Object System.Collections.ArrayList
$procs = New-Object System.Collections.ArrayList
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
    [void]$script:procs.Add($p)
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

$exitCode = 1
try {
# 1. La maison : libraries copiées (lecture seule de la source), jars construits, AxionEngine du pin.
$fresh = -not (Test-Path (Join-Path $Dir 'libraries'))
New-Item -ItemType Directory -Force $Dir | Out-Null
if ($fresh) {
    & robocopy.exe (Join-Path $ForgeSource 'libraries') (Join-Path $Dir 'libraries') /E /NFL /NDL /NJH /NJS /NP | Out-Null
}
if ($AcceptEula) { Set-Content -LiteralPath $eula -Encoding ASCII -Value @('# Acceptation explicite de la personne qui a lancé le script avec -AcceptEula.', 'eula=true') }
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
# Les astéroïdes se posent lentement (10 blocs par seconde) : le serveur est tué pendant que `Sites` en bâtit un.
Set-Content -LiteralPath (Join-Path $defaults 'eriniumspace_example-server.toml') -Encoding ASCII -Value @('siteBlocksPerSecond = 10')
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
# Deux poses lentes, tuées ensemble : une plate-forme capturée puis posée par `/space base place`, et la construction du premier
# astéroïde par `Sites` (le serveur dédié l'ouvre comme une navette : `/space site build`).
[void](Say $p 'forceload add 0 0 48 48' '' 4)
Start-Sleep -Seconds 6
[void](Say $p 'fill 0 90 0 6 90 6 minecraft:quartz_block' '' 3)
[void](Say $p 'space base capture pad 0 90 0 6 90 6' 'Captured|failed' 2 30)
$siteStart = Say $p 'space site build' 'Building|already built|cannot|There is no' 2 30
Check 'la visite du premier astéroïde lance sa construction' (@($siteStart | Where-Object { $_ -match 'Building .*\.\.\.' }).Count -gt 0) ($siteStart -join ' ')
[void](Say $p 'space base place pad 40 90 40 2' '' 3)
# On attend que les DEUX poses aient écrit : sinon l'arrêt ne prouverait rien du retour arrière.
$writing = 0
for ($i = 0; $i -lt 60 -and $writing -lt 2; $i++) {
    $jobsNow = Say $p 'space structure jobs' '' 1
    $writing = @($jobsNow | Where-Object { $_ -match ': RUNNING ([1-9]|\d\d)%' }).Count
}
Check 'les deux poses (base et astéroïde) avaient déjà écrit quand le serveur est tué' ($writing -ge 2) ("$writing pose(s) en cours avec une progression")
$wrote = @((Say $p 'execute if block 40 90 40 minecraft:quartz_block' '' 1) | Where-Object { $_ -match 'Test passed' }).Count -gt 0
Check 'le premier bloc de la pose de base est écrit avant l''arrêt' $wrote ''
# Le monde est sauvegardé AVANT l'arrêt : ce qui est écrit ne peut disparaître que si le moteur le défait au redémarrage.
[void](Say $p 'save-all flush' 'Saved the game' 3 60)
Stop-Tree $p
Start-Sleep -Seconds 3
Check 'le serveur est arrêté brutalement pendant les poses' ($p.HasExited) 'taskkill /F /T de son arbre'

# 3. Seconde partie : même monde, redémarrage (le journal de la première est mis de côté, pour ne lire que le neuf).
Move-Item -LiteralPath $log -Destination (Join-Path $Dir 'logs\partie1.log') -Force
# Le serveur est arrêté : la reprise de la construction va à pleine vitesse (le réglage du monde, pas celui des défauts).
$serverConfig = Join-Path $Dir 'world\serverconfig\eriniumspace_example-server.toml'
$paced = (Test-Path -LiteralPath $serverConfig) -and ((Get-Content -LiteralPath $serverConfig) -match 'siteBlocksPerSecond')
Check 'le réglage de l''exemple (10 blocs par seconde) était bien celui du monde' $paced $serverConfig
if ($paced) {
    (Get-Content -LiteralPath $serverConfig) -replace 'siteBlocksPerSecond\s*=\s*\d+', 'siteBlocksPerSecond = 0' | Set-Content -LiteralPath $serverConfig -Encoding ASCII
}
$t2 = Get-Date
$p2 = Start-Server
$restarted = Wait-Done $p2
Check 'le serveur redémarre sur le monde laissé par l''arrêt brutal' $restarted ("{0:N0} s" -f ((Get-Date) - $t2).TotalSeconds)
if ($restarted) {
    # La PREUVE du retour arrière : une ligne « défait » par travail interrompu, dans le journal du moteur.
    $undone = @()
    for ($i = 0; $i -lt 60 -and $undone.Count -lt 2; $i++) {
        $undone = @(Log-Lines | Where-Object { $_ -match 'that a stop had interrupted is undone' })
        if ($undone.Count -lt 2) { Start-Sleep -Seconds 1 }
    }
    Check 'le moteur a défait les deux poses interrompues (ligne du journal, une par travail)' ($undone.Count -ge 2) ("$($undone.Count) ligne(s)")
    $undone | Select-Object -First 4 | ForEach-Object { Write-Output ('    ' + $_) }
    [void](Say $p2 'forceload add 0 0 48 48' '' 4)
    Start-Sleep -Seconds 4
    [void](Say $p2 'space structure jobs')
    $zone = Say $p2 'execute if block 40 90 40 minecraft:quartz_block' '' 3
    $origin = Say $p2 'execute if block 0 90 0 minecraft:quartz_block' '' 3
    Check 'la plate-forme source est toujours là' (@($origin | Where-Object { $_ -match 'Test passed' }).Count -gt 0) ($origin -join ' ')
    Check 'le bloc que la pose interrompue avait écrit (et sauvegardé) n''est plus là' (@($zone | Where-Object { $_ -match 'Test failed' }).Count -gt 0) ($zone -join ' ')
    # La visite suivante bâtit de nouveau l'astéroïde dont la pose a été défaite (drapeau Pending de sa région).
    $again = Say $p2 'space site build' 'Building|already built|cannot|There is no' 2 30
    Check 'la visite suivante reprend la construction de l''astéroïde (il n''était pas bâti)' (@($again | Where-Object { $_ -match 'Building .*\.\.\.' }).Count -gt 0) ($again -join ' ')
    $built = $false
    for ($i = 0; $i -lt 180 -and -not $built; $i++) {
        $built = @(Log-Lines | Where-Object { $_ -match 'the site \S+ is built' }).Count -gt 0
        if (-not $built) { Start-Sleep -Seconds 1 }
    }
    Check 'l''astéroïde interrompu est bâti à la visite suivante' $built ''
    $second = Say $p2 'space site build' 'Building|already built|cannot|There is no' 2 30
    Check 'une troisième visite trouve l''astéroïde bâti, sans le rebâtir' (@($second | Where-Object { $_ -match 'already built' }).Count -gt 0) ($second -join ' ')
    $jobs = @(Log-Lines | Where-Object { $_ -match 'tructure' })
    Write-Host ('lignes « structure » du journal : ' + $jobs.Count)
    $jobs | Select-Object -First 6 | ForEach-Object { Write-Host ('    ' + $_) }
    [void](Say $p2 'space surface' '' 3)
    if ($world -ne '') {
        $reopen = Say $p2 "space surface prepare $body $surface" ' is \S+' 2 60
        Check 'le monde de la planète se rouvre après le redémarrage' (@($reopen | Where-Object { $_ -match ' is ' + [regex]::Escape($world) }).Count -gt 0) ($reopen -join ' ')
        [void](Say $p2 "execute in $world run forceload add 0 0" '' 5)
        $gold = Say $p2 "execute in $world if block 0 100 0 minecraft:gold_block" '' 3
        Check 'le bloc posé avant l''arrêt est toujours là' (@($gold | Where-Object { $_ -match 'Test passed' }).Count -gt 0) ($gold -join ' ')
    }
    # Une sortie vide ne prouve rien : la ligne « no problem found » doit y être, et aucune ligne de problème.
    $check = Say $p2 'space check' 'no problem found|problem' 2 30
    Check '/space check après redémarrage (ligne « no problem found », aucun problème)' (
        (@($check | Where-Object { $_ -match 'Space data: no problem found' }).Count -gt 0) -and
        (@($check | Where-Object { $_ -match 'problem' -and $_ -notmatch 'no problem found' }).Count -eq 0)) ($check -join ' ')
    Send $p2 'stop'
    $exited = $p2.WaitForExit(90000)
    Check 'arrêt propre par la commande stop' $exited ''
}
$errors = @((Log-Lines) | Where-Object { $_ -match '/(ERROR|FATAL)\]|Exception' })
Write-Output ("lignes d'erreur dans le journal de la seconde partie : " + $errors.Count)
$errors | Select-Object -First 15 | ForEach-Object { Write-Output ('    ' + $_) }
Copy-Item $log (Join-Path $Dir 'latest-partie2.log') -ErrorAction SilentlyContinue
Write-Output '--- résumé ---'
$results | ForEach-Object { Write-Output $_ }
if (($results | Where-Object { $_ -like 'FAIL*' }).Count -gt 0) { $exitCode = 1 } else { $exitCode = 0 }
} finally {
    # Quoi qu'il arrive (échec d'une vérification, erreur du script), aucun serveur de ce script ne reste sur le port.
    foreach ($proc in $procs) { try { Stop-Tree $proc } catch { } }
}
exit $exitCode
