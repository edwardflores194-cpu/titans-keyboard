# Titans Keyboard 1.4.0 · Comprueba la huella del «modelo propio del teléfono» en la PC (Windows).
#
# Qué hace: baja el archivo del modelo desde Hugging Face (unos 1,6 GB) a una carpeta temporal, dice su tamaño exacto
# en bytes y su SHA-256, y los compara con lo que trae el teclado. No envía nada tuyo y no toca el teclado.
#
# Cómo correrlo (PowerShell, no hace falta ser administrador):
#   powershell -ExecutionPolicy Bypass -File .\modelo-propio-sha256.ps1
# Al final dice «COINCIDE» o «NO COINCIDE». Si no coincide, abre un «issue» con las líneas de resultado.
# Si quieres conservar el archivo descargado, agrega -Conservar (si no, se borra al terminar).

param([switch]$Conservar)

$ErrorActionPreference = 'Stop'

# Lo que trae el teclado (ModeloPropio.kt). Si cambian aquí, hay que cambiarlos allá también.
$Nombre   = 'Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task'
$Revision = '60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b'   # commit fijo del repositorio
$Url      = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/$Revision/$Nombre"
$Bytes    = 1597913616
$Sha256   = '8d867a7c93a6acf2892f08e0174e2f6f351ad256b7e3cfb6d6cd9c89794b42e0'

$Carpeta = Join-Path $env:TEMP 'titans-modelo-propio'
New-Item -ItemType Directory -Force -Path $Carpeta | Out-Null
$Destino = Join-Path $Carpeta $Nombre
# Siempre desde cero: una copia vieja o a medias de otra corrida no debe mezclarse con esta.
if (Test-Path $Destino) { Remove-Item -Force $Destino }

Write-Host "Descargando $Nombre (unos 1,6 GB). Puede tardar varios minutos..."
$curl = Join-Path $env:SystemRoot 'System32\curl.exe'
if (Test-Path $curl) {
    # curl.exe de Windows: sigue las redirecciones de Hugging Face.
    & $curl -L --fail --retry 3 -o $Destino $Url
    if ($LASTEXITCODE -ne 0) { throw "curl.exe no pudo descargar (código $LASTEXITCODE)." }
} else {
    $ProgressPreference = 'SilentlyContinue'  # sin la barra, Invoke-WebRequest baja mucho más rápido
    Invoke-WebRequest -Uri $Url -OutFile $Destino -UseBasicParsing
}

$Tamano = (Get-Item $Destino).Length
Write-Host "Calculando el SHA-256..."
$Huella = (Get-FileHash -Algorithm SHA256 -Path $Destino).Hash.ToLower()

Write-Host ""
Write-Host "===== RESULTADO (copia estas líneas) ====="
Write-Host "Archivo:          $Nombre"
Write-Host "Commit:           $Revision"
Write-Host "Tamaño real:      $Tamano bytes"
Write-Host "Tamaño esperado:  $Bytes bytes"
Write-Host "SHA-256 real:     $Huella"
Write-Host "SHA-256 esperado: $Sha256"
if ($Tamano -eq $Bytes -and $Huella -eq $Sha256) {
    Write-Host "COINCIDE: el teclado aceptará este archivo." -ForegroundColor Green
} else {
    Write-Host "NO COINCIDE: el teclado rechazaría el archivo. Abre un issue en el repositorio con estas líneas." -ForegroundColor Yellow
}
Write-Host "=========================================="

if (-not $Conservar) {
    Remove-Item -Force $Destino
    Write-Host "Se borró la copia temporal ($Carpeta)."
} else {
    Write-Host "El archivo quedó en: $Destino"
}
