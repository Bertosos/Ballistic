# Pixelschleifen des Rechenkerns (Nativ.kt). -ffp-contract=off: gleiche Kommazahlen wie in Kotlin.
LOCAL_PATH := $(call my-dir)/../../../../kern/src/main/c
include $(CLEAR_VARS)
LOCAL_MODULE := ballistic
LOCAL_SRC_FILES := pixel.c
LOCAL_CFLAGS := -O3 -ffp-contract=off -Wall -Werror
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384
include $(BUILD_SHARED_LIBRARY)
