param([Parameter(Mandatory)][string]$Sdk, [Parameter(Mandatory)][string]$Work,
      [string]$Source, [ValidateSet('arm64-v8a','x86_64')][string[]]$Abi=@('arm64-v8a','x86_64'))
$ErrorActionPreference = 'Stop'
$revision = 'a7a98e0fffed794396b3fbad4dcdbbc184963645'
$Work = [IO.Path]::GetFullPath($Work)
New-Item -ItemType Directory -Force $Work | Out-Null
if (!$Source) {
    $archive = Join-Path $Work 'llama-b6500.tgz'
    Invoke-WebRequest "https://codeload.github.com/ggml-org/llama.cpp/tar.gz/$revision" -OutFile $archive
    if ((Get-FileHash $archive).Hash -ne '4D78E6AA4A9124B58DFF994416525294FBAB2990FE905A640D4CBD26BF563A31') { throw 'llama.cpp source hash mismatch' }
    tar.exe -xzf $archive -C $Work
    if ($LASTEXITCODE) { throw 'Archive extraction failed' }
    $Source = Join-Path $Work "llama.cpp-$revision"
}
$cmake = Join-Path $Sdk 'cmake/3.22.1/bin/cmake.exe'
$ninja = Join-Path $Sdk 'cmake/3.22.1/bin/ninja.exe'
$toolchain = Join-Path $Sdk 'ndk/28.2.13676358/build/cmake/android.toolchain.cmake'
foreach ($arch in $Abi) {
    $build = Join-Path $Work $arch
    & $cmake -S "$PSScriptRoot/src/main/cpp" -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$ninja" "-DCMAKE_TOOLCHAIN_FILE=$toolchain" "-DLLAMA_SOURCE_DIR=$Source" "-DANDROID_ABI=$arch" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
    if ($LASTEXITCODE) { throw "CMake configure failed: $arch" }
    & $cmake --build $build --target ghost_model --parallel 4
    if ($LASTEXITCODE) { throw "JNI build failed: $arch" }
    $dest = Join-Path $PSScriptRoot "src/main/jniLibs/$arch"
    New-Item -ItemType Directory -Force $dest | Out-Null
    Copy-Item -Force -LiteralPath (Join-Path $build 'libghost_model.so') -Destination $dest
    $strip = Join-Path $Sdk 'ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe'
    & $strip --strip-unneeded (Join-Path $dest 'libghost_model.so')
    if ($LASTEXITCODE) { throw "JNI strip failed: $arch" }
}
