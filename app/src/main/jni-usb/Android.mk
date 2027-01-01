LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := fk2usb
LOCAL_SRC_FILES := fk2usb.c
LOCAL_CFLAGS := -Wall -O2
include $(BUILD_SHARED_LIBRARY)
