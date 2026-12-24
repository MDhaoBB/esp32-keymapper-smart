# P4 supplies its own page adapter; S3-B keeps the original Wi-Fi controls.
set(KM_WEB_DIR "${CMAKE_CURRENT_LIST_DIR}")
if(NOT KM_WEB_BUILDER)
    set(KM_WEB_BUILDER "${KM_WEB_DIR}/build_smart.py")
endif()
set(KM_WEB_HTML "${CMAKE_CURRENT_BINARY_DIR}/web/CHY.html")
set(KM_WEB_FILES "${KM_WEB_HTML}" "${KM_WEB_DIR}/profile.js" "${KM_WEB_DIR}/hand.js")
if(NOT CMAKE_BUILD_EARLY_EXPANSION)
    idf_build_get_property(KM_PYTHON PYTHON)
    execute_process(COMMAND "${KM_PYTHON}" "${KM_WEB_BUILDER}" "${KM_WEB_DIR}/CHY.html" "${KM_WEB_HTML}"
                    RESULT_VARIABLE KM_WEB_RESULT)
    if(NOT KM_WEB_RESULT STREQUAL "0")
        message(FATAL_ERROR "Cannot build smart layout page: ${KM_WEB_RESULT}")
    endif()
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
                 "${KM_WEB_DIR}/CHY.html" "${KM_WEB_BUILDER}" "${KM_WEB_DIR}/build_smart.py"
                 "${KM_WEB_DIR}/layout-worker.js" "${KM_WEB_DIR}/layout-ui.html"
                 "${KM_WEB_DIR}/../../android-app/res/raw/layout_features.bin")
endif()
