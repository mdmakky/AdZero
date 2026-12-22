# libadzfwd: the M2 forwarding engine (lwIP 2.2.1 vendored under third_party/lwip, see third_party/PATCHES.md).
cmake_minimum_required(VERSION 3.22)
project(adzfwd C)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(LWIP_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/lwip/src)
# Disabled modules (DHCP, PPP, ...) compile to nothing under port/lwipopts.h.
file(GLOB LWIP_SRCS ${LWIP_DIR}/core/*.c ${LWIP_DIR}/core/ipv4/*.c ${LWIP_DIR}/core/ipv6/*.c)
set(ADZ_SRCS engine.c tcp.c udp.c ip.c)
set(ADZ_INCLUDES ${CMAKE_CURRENT_SOURCE_DIR} ${CMAKE_CURRENT_SOURCE_DIR}/port ${LWIP_DIR}/include)

# -Werror applies to AdZero's own files only, never to lwIP.
set_source_files_properties(${ADZ_SRCS} PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Werror")
set_source_files_properties(${LWIP_SRCS} PROPERTIES COMPILE_OPTIONS "-w")

if(ANDROID)
    # The JNI bridge joins the Android library only.
    set_source_files_properties(jni.c PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Werror")
    add_library(adzfwd SHARED ${ADZ_SRCS} jni.c ${LWIP_SRCS})
    target_include_directories(adzfwd PRIVATE ${ADZ_INCLUDES})
    # Reproducible builds (docs/m5/lane-lr.md): lwIP's asserts embed __FILE__, and the debug info and
    # build ID would otherwise carry the checkout's absolute path. The compilation directory is set
    # directly because the compiler sees its resolved path (/private/tmp, not /tmp, on macOS).
    target_compile_options(adzfwd PRIVATE -O2
        "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=."
        "-ffile-prefix-map=${CMAKE_BINARY_DIR}=build"
        -fdebug-compilation-dir=build)
    target_link_libraries(adzfwd android log)
endif()

option(ADZ_HOST_TESTS "Build the host test harness (macOS, Linux)" OFF)
option(ADZ_SANITIZE "Build with ASan and UBSan" OFF)
if(ADZ_HOST_TESTS)
    if(ADZ_SANITIZE)
        add_compile_options(-fsanitize=address,undefined -fno-omit-frame-pointer -fno-sanitize-recover=undefined)
        add_link_options(-fsanitize=address,undefined)
    endif()
    add_library(adzfwd_core STATIC ${ADZ_SRCS} ${LWIP_SRCS})
    target_include_directories(adzfwd_core PUBLIC ${ADZ_INCLUDES})
    target_compile_definitions(adzfwd_core PUBLIC ADZ_HOST_TESTS)
    find_package(Threads REQUIRED)
    set(ADZ_TEST_SRCS test/host_tests.c test/tun_pair.c)
    set_source_files_properties(${ADZ_TEST_SRCS} PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Werror")
    add_executable(adzfwd_host_tests ${ADZ_TEST_SRCS})
    target_link_libraries(adzfwd_host_tests adzfwd_core Threads::Threads)
    set_source_files_properties(test/fuzz_packets.c PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Werror")
    add_executable(adzfwd_fuzz test/fuzz_packets.c test/tun_pair.c)
    target_link_libraries(adzfwd_fuzz adzfwd_core Threads::Threads)
endif()
