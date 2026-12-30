#!/bin/bash
# Builds all shaders and the host programs for this PC (Cygwin gcc) and Android (NDK clang), in parallel.
set -e
cd "$(dirname "$0")"; mkdir -p build/inc build/spv
N=/c/Users/zresa/Android/Sdk/ndk/28.2.13676358; LL=$N/toolchains/llvm/prebuilt/windows-x86_64
[ -d build/inc/vulkan ] || cp -r $LL/sysroot/usr/include/vulkan $LL/sysroot/usr/include/vk_video build/inc/
# Shaders target Vulkan 1.2 and state their tile sizes as plain numbers: the S23 Ultra's driver (V@0676.79, July 2026) ignores tile sizes written the
# Vulkan 1.3 way or set through specialisation constants, and then leaves out most rows without any error. tests/check_phone.sh would show it.
pids=(); mkdir -p build/spv11; GL=$N/shader-tools/windows-x86_64/glslc.exe
newer() { [ "$1" -nt "$2" ] || [ shaders/common.glsl -nt "$2" ] || [ shaders/params.glsl -nt "$2" ] || [ shaders/repair.glsl -nt "$2" ]; }
# every shader in the form for Vulkan 1.2, and the app's also in the older one for Vulkan 1.1 (the S22 may not have more); three also with small blocks, see film_tile in host/film.h
for s in shaders/*.comp tests/shaders/*.comp; do
  [ -f "$s" ] || continue; n=$(basename "$s" .comp); o=build/spv/$n.spv; newer "$s" "$o" && { $GL --target-env=vulkan1.2 -O -Ishaders "$s" -o "$o" & pids+=($!); }
  case $s in tests/*) continue;; esac; o=build/spv11/$n.spv; newer "$s" "$o" && { $GL --target-env=vulkan1.1 -O -Ishaders "$s" -o "$o" & pids+=($!); }
  # and those that read tables also without textures, see TABLE_DATA in common.glsl
  case $n in raw|bin|expose|calmfind|linear|filter|inhibit|print|printn) for v in "" 11; do o=build/spv$v/${n}t.spv; e=$([ -z "$v" ] && echo 2 || echo 1); newer "$s" "$o" && { $GL --target-env=vulkan1.$e -O -Ishaders -DNOTEX "$s" -o "$o" & pids+=($!); }; if [ $n = print ] || [ $n = printn ]; then o=build/spv$v/${n}16t.spv; newer "$s" "$o" && { $GL --target-env=vulkan1.$e -O -Ishaders -DNOTEX -DGX=16 "$s" -o "$o" & pids+=($!); }; fi; done;; esac
  case $n in green|redblue) d=-DG=16;; print|printn) d=-DGX=16;; *) continue;; esac
  for v in "" 11; do o=build/spv$v/${n}16.spv; newer "$s" "$o" && { $GL --target-env=vulkan1.$([ -z "$v" ] && echo 2 || echo 1) -O -Ishaders $d "$s" -o "$o" & pids+=($!); }; done
done
for h in ${HOSTS:-vkrun}; do
  PATH=/c/cygwin/bin:$PATH gcc -std=gnu11 -O2 -Wall -Werror=unused-variable -Wno-misleading-indentation -Ibuild/inc host/$h.c -o build/$h.exe -lm -lpthread & pids+=($!)
  $LL/bin/clang.exe --target=aarch64-linux-android34 -std=gnu11 -O3 -march=armv8-a -mtune=cortex-x3 -Wall -Werror=unused-variable -Wno-misleading-indentation host/$h.c -o build/${h}_android -ldl -lm & pids+=($!)
done
for p in "${pids[@]}"; do wait $p; done
# the app only ever sees shaders built together, so their shared parameter layout cannot drift apart
mkdir -p assets/spv assets/spv11; for s in raw linear bin green redblue expose calmfind calmwide calm survey filter glowdown glowrow glow emulsion inhibit print dct green16 redblue16 print16 rawt bint exposet calmfindt lineart filtert inhibitt printt print16t printn printn16 printnt printn16t; do for v in "" 11; do [ -f build/spv$v/$s.spv ] && cp build/spv$v/$s.spv assets/spv$v/; done; done
