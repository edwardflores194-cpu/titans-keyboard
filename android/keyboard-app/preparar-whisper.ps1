param(
    [Parameter(Mandatory)][string]$Ndk,
    [Parameter(Mandatory)][string]$Cmake,
    [Parameter(Mandatory)][string]$Ninja,
    [Parameter(Mandatory)][string]$ArchivoWhisper,
    [Parameter(Mandatory)][string]$Trabajo,
    [Parameter(Mandatory)][string]$Insumos
)
$ErrorActionPreference = 'Stop'
$archivo = (Resolve-Path -LiteralPath $ArchivoWhisper).Path
$esperado = 'b26f30e52c095ccb75da40b168437736605eb280de57381887bf9e2b65f31e66'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $archivo).Hash -ne $esperado) {
    throw 'SHA-256 incorrecto para el fuente de whisper.cpp 1.8.4'
}
$ndkPath = (Resolve-Path -LiteralPath $Ndk).Path
if (-not (Select-String -LiteralPath (Join-Path $ndkPath 'source.properties') -Pattern '^Pkg.Revision\s*=\s*28\.2\.13676358$')) {
    throw 'Se requiere Android NDK r28c'
}
$destino = [IO.Directory]::CreateDirectory($Insumos).FullName
$absoluto = [IO.Directory]::CreateDirectory($Trabajo).FullName
$carpeta = Join-Path $absoluto ([guid]::NewGuid().ToString('N').Substring(0, 8))
[IO.Directory]::CreateDirectory($carpeta) | Out-Null
tar.exe -xf $archivo -C $carpeta
if ($LASTEXITCODE) { throw 'No se pudo extraer Whisper' }
$fuente = Join-Path $carpeta 'whisper.cpp-1.8.4'
$build = Join-Path $carpeta 'build'
$cmakePath = (Resolve-Path -LiteralPath $Cmake).Path
$ninjaPath = (Resolve-Path -LiteralPath $Ninja).Path
& $cmakePath -S (Join-Path $PSScriptRoot 'src/main/cpp') -B $build -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninjaPath" "-DCMAKE_TOOLCHAIN_FILE=$ndkPath/build/cmake/android.toolchain.cmake" `
    '-DANDROID_ABI=arm64-v8a' '-DANDROID_PLATFORM=android-31' '-DANDROID_STL=c++_static' `
    '-DCMAKE_BUILD_TYPE=Release' "-DWHISPER_SOURCE=$fuente"
if ($LASTEXITCODE) { throw 'No se pudo configurar Whisper' }
& $cmakePath --build $build --parallel 4
if ($LASTEXITCODE) { throw 'No se pudo compilar Whisper' }

$abi = [IO.Directory]::CreateDirectory((Join-Path $destino 'jni/arm64-v8a')).FullName
$lib = Join-Path $abi 'libtitans_whisper.so'
Copy-Item -LiteralPath (Join-Path $build 'libtitans_whisper.so') -Destination $lib
(Get-FileHash -Algorithm SHA256 -LiteralPath $lib).Hash.ToLowerInvariant() |
    Set-Content -LiteralPath (Join-Path $destino 'whisper-jni.sha256') -Encoding ascii
