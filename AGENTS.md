# TurtleLauncher

Sau mỗi lần làm xong yêu cầu, luôn đưa link tải APK arm64-v8a mới nhất kèm SHA-256:

- https://github.com/knmusic321-coder/TurtleLauncher/releases/download/latest-apk/TurtleLauncher-arm64-v8a.apk
- https://github.com/knmusic321-coder/TurtleLauncher/releases/download/latest-apk/TurtleLauncher-arm64-v8a.apk.sha256

Job `build-arm64` trong `.github/workflows/build.yml` ghi đè file này sau mỗi push lên `main`
(bản chỉ chứa `lib/arm64-v8a`). Chỉ đưa link khi `curl -sIL` trả 200; bản universal
`TurtleLauncher-v<version>.apk` vẫn nằm cùng release.

Tính năng mới (nhất là tính năng tự chạy/thay đổi hành vi mà người dùng không chủ động bật) phải
mặc định TẮT: `BooleanSettingUnit("key", false)`, và người dùng tự bật trong Settings.

