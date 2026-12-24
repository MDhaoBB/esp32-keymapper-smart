include("${CMAKE_CURRENT_LIST_DIR}/../web/smart.cmake")
idf_component_register(SRCS "main.c" "usb.c" "applink.c" "web.c" "usbid.c" INCLUDE_DIRS "."
                       REQUIRES kmlink mapper esp_driver_uart esp_timer nvs_flash esp_wifi esp_netif esp_event esp_http_server esp_driver_gpio esp_driver_rmt bootloader_support mbedtls
                       EMBED_TXTFILES ${KM_WEB_FILES})
