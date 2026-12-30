#pragma once
#include <jni.h>
#include <stdint.h>
typedef struct { uint32_t width, height, stride; int32_t format; uint32_t flags; } AndroidBitmapInfo;
enum { ANDROID_BITMAP_FORMAT_RGBA_8888 = 1 };
static int AndroidBitmap_getInfo(JNIEnv *e, jobject b, AndroidBitmapInfo *i) { (void)e; (void)b; (void)i; return -1; }
static int AndroidBitmap_lockPixels(JNIEnv *e, jobject b, void **p) { (void)e; (void)b; (void)p; return -1; }
static int AndroidBitmap_unlockPixels(JNIEnv *e, jobject b) { (void)e; (void)b; return -1; }
