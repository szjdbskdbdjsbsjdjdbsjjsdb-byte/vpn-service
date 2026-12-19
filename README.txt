VPN service - مشروع أندرويد (Kotlin + Xray core)

البناء:
1) ارفع محتويات المشروع إلى مستودع GitHub.
2) افتح تبويب Actions وشغّل Build VPN service APK.
3) بعد نجاح البناء نزّل artifact باسم VPN-service-debug-apk.

تقوم GitHub Actions بتنزيل مكتبة libv2ray.aar ثم بناء APK باستخدام Java 17 وAndroid SDK 34.
للبناء محلياً، ضع ملف libv2ray.aar داخل app/libs/ قبل تشغيل ./gradlew assembleDebug.
