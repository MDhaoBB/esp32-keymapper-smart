param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Platform = 'android-34-ext10',
    [string]$Tools = '34.0.0'
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
function Run([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed: $LASTEXITCODE" }
}
Push-Location $PSScriptRoot
try {
    $sdkJar = Join-Path $Sdk "platforms/$Platform/android.jar"
    $bt = Join-Path $Sdk "build-tools/$Tools"
    $java = Join-Path $Jdk 'bin/java.exe'
    $aapt = Join-Path $bt 'aapt2.exe'
    $pkg = 'com.diy.keymapper.layout'
    $out = Join-Path $PSScriptRoot ('build/layout-' + [guid]::NewGuid().ToString('N'))
    $null = New-Item -Type Directory -Path "$out/gen","$out/classes" -Force
    $key = Join-Path $PSScriptRoot '../.tools/layout-test.p12'
    if (!(Test-Path -LiteralPath $key)) {
        $null = New-Item -Type Directory -Force -Path '../.tools'
        Run "$Jdk/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storepass','android','-alias','layout','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Layout local test')
    }
    [xml]$manifest = Get-Content -Raw -Encoding UTF8 AndroidManifest.xml
    $ns = 'http://schemas.android.com/apk/res/android'
    foreach ($provider in $manifest.manifest.application.provider) {
        $old = $provider.GetAttribute('authorities',$ns)
        $null = $provider.SetAttribute('authorities',$ns,$old.Replace('com.diy.keymapper',$pkg))
    }
    $manifest.Save("$out/AndroidManifest.xml")
    Run $aapt @('compile','--dir','res','-o',"$out/res.zip")
    Run $aapt @('link','-I',$sdkJar,'--manifest',"$out/AndroidManifest.xml",'--rename-manifest-package',$pkg,'--java',"$out/gen",'-o',"$out/base.apk","$out/res.zip")
    $sources = @(Get-ChildItem -Recurse -Path 'src',"$out/gen" -Filter '*.java' | ForEach-Object FullName)
    Run "$Jdk/bin/javac.exe" (@('-nowarn','-encoding','UTF-8','--source','11','--target','11','-classpath',$sdkJar,'-d',"$out/classes") + $sources)
    Run "$Jdk/bin/jar.exe" @('cf',"$out/classes.jar",'-C',"$out/classes",'.')
    Run $java @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--min-api','26','--lib',$sdkJar,'--output',$out,"$out/classes.jar")
    Run "$Jdk/bin/jar.exe" @('uf',"$out/base.apk",'-C',$out,'classes.dex')
    Run "$bt/zipalign.exe" @('-f','4',"$out/base.apk","$out/aligned.apk")
    $apk = Join-Path $PSScriptRoot 'build/HYA-Layout.apk'
    Run $java @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$key,'--ks-pass','pass:android','--out',$apk,"$out/aligned.apk")
    Run $java @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose',$apk)
    Write-Output $apk
} finally { Pop-Location }
