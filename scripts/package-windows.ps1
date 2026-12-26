# Run after gradlew.bat createDist. No WiX, network, signing, or publishing required.
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $version = (Get-Content gradle.properties | Where-Object { $_ -match '^version=' }) -replace '^version=', ''
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Invalid version $version" }
    $jdk = if (Test-Path 'jdk-21/bin/jpackage.exe') { (Resolve-Path jdk-21).Path } else { $env:JAVA_HOME }
    $dist = (Resolve-Path 'build/myigv-dist').Path
    $manifest = [IO.Compression.ZipFile]::OpenRead("$dist/lib/myigv.jar")
    try {
        $reader = [IO.StreamReader]::new($manifest.GetEntry('META-INF/MANIFEST.MF').Open())
        try { $stamp = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($stamp -notmatch "(?m)^Implementation-Version: $([regex]::Escape($version))\s*$") {
            throw 'Stale JAR. Run gradlew.bat createDist before packaging.'
        }
    } finally { $manifest.Dispose() }
    $stage = Join-Path (Resolve-Path build) "jp/portable-$version-$([guid]::NewGuid().ToString('N').Substring(0,8))"
    New-Item -ItemType Directory -Path $stage | Out-Null
    $runtime = "$stage/runtime"
    & "$jdk/bin/jlink.exe" --add-modules ALL-MODULE-PATH --strip-debug --no-man-pages --no-header-files --output $runtime
    if ($LASTEXITCODE) { throw "jlink failed with $LASTEXITCODE" }
    $options = @('--type','app-image','--name','myigv','--app-version',$version,'--vendor','junjunlab',
        '--runtime-image',$runtime,'--module-path',"$dist/lib",'--module','org.igv/org.broad.igv.ui.Main',
        '--icon','resources/IGV_64.ico','--app-content',"$dist/pack",'--dest',"$stage/image")
    foreach ($flag in @('-Xmx4g','-Dproduction=true','-Djava.net.preferIPv4Stack=true','-Dsun.java2d.noddraw=true')) {
        $options += @('--java-options',$flag)
    }
    & "$jdk/bin/jpackage.exe" @options
    if ($LASTEXITCODE) { throw "jpackage failed with $LASTEXITCODE" }
    $base = "$stage/image/myigv"
    if (!(Test-Path "$base/pack/manifest.tsv")) { throw 'Missing offline pack.' }
    if ((Get-FileHash "$base/app/mods/myigv.jar").Hash -ne (Get-FileHash "$dist/lib/myigv.jar").Hash) {
        throw 'App image contains an unexpected JAR.'
    }
    $cfg = "$base/app/myigv.cfg"
    'java-options=-Dmyigv.dir=$APPDIR\..\myigv_data' | Add-Content $cfg -Encoding ascii
    $flags = Get-Content scripts/igv.args | Where-Object { $_ -and -not $_.StartsWith('#') }
    foreach ($flag in (($flags -join ' ') -split '\s+(?=-)')) {
        if ($flag) { ('java-options='+($flag -replace '^--add-exports\s+','--add-exports=')) | Add-Content $cfg -Encoding ascii }
    }
    Copy-Item -LiteralPath "CHANGELOG-$version.md", 'license.txt', 'scripts/igv.args' -Destination $base
    New-Item -ItemType Directory -Path "$base/examples","$base/genomes/sizes" | Out-Null
    Copy-Item -Path examples/figure-*.properties -Destination "$base/examples"
    Copy-Item -LiteralPath genomes/sizes/hg38.chrom.sizes -Destination "$base/genomes/sizes"
    $launch = Get-Content scripts/figure-batch.bat | Where-Object { $_ -match '^"%JAVA%" ' }
    if (!$launch) { throw 'Missing batch launcher.' }
    @('@echo off','setlocal','set "DIST=%~dp0"','set "JAVA=%DIST%runtime\bin\java.exe"',
        $launch.Replace('%DIST%lib','%DIST%app\mods'),'exit /b %errorlevel%') |
        Set-Content "$base/figure-batch.bat" -Encoding ascii
    $out = New-Item -ItemType Directory -Force -Path 'build/distributions'
    $target = Join-Path $out.FullName "myigv-$version-win-app.zip"
    $tmp = "$stage/portable.zip"
    [IO.Compression.ZipFile]::CreateFromDirectory($base,$tmp,[IO.Compression.CompressionLevel]::Fastest,$true)
    if (Test-Path $target) {
        [IO.File]::Replace($tmp,$target,"$stage/previous.zip")
    } else { [IO.File]::Move($tmp,$target) }
    foreach ($zip in @($target, (Join-Path $out.FullName "myigv-$version.zip"))) {
        if (!(Test-Path -LiteralPath $zip -PathType Leaf)) { continue }
        $name = [IO.Path]::GetFileName($zip)
        $hash = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLowerInvariant()
        $temporary = Join-Path $stage "$name.sha256"
        [IO.File]::WriteAllText($temporary, "$hash  $name`n", [Text.Encoding]::ASCII)
        if (Test-Path -LiteralPath "$zip.sha256") {
            [IO.File]::Replace($temporary, "$zip.sha256", (Join-Path $stage "previous-$name.sha256"))
        } else { [IO.File]::Move($temporary, "$zip.sha256") }
    }
    Get-Item $target | Select-Object FullName, Length
} finally { Pop-Location }
