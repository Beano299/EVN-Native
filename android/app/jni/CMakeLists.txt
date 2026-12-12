cmake_minimum_required(VERSION 3.22)
project(EVNovaAndroid LANGUAGES C)

include(FetchContent)
find_package(Python3 REQUIRED COMPONENTS Interpreter)

set(EVN_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../.." )
get_filename_component(EVN_ROOT "${EVN_ROOT}" ABSOLUTE)

execute_process(
    COMMAND "${Python3_EXECUTABLE}" "${EVN_ROOT}/tools/gen_builtin_fonts.py"
    WORKING_DIRECTORY "${EVN_ROOT}"
    RESULT_VARIABLE FONT_GEN_RESULT
)
if(NOT FONT_GEN_RESULT EQUAL 0)
    message(FATAL_ERROR "Could not generate the built-in font header")
endif()

set(SDL_TEST OFF CACHE BOOL "" FORCE)
set(SDL_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SDL_INSTALL OFF CACHE BOOL "" FORCE)
FetchContent_Declare(SDL3
    GIT_REPOSITORY https://github.com/libsdl-org/SDL.git
    GIT_TAG release-3.4.16
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(SDL3)

add_subdirectory(src)
