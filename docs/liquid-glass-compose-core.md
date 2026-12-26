# Liquid Glass Compose — Bước 1–2

## Cấu trúc dự kiến

```text
com.endiq.turtlelauncher.ui.liquidglass/
├── GlassEnvironment.kt       # GlassQuality, backdrop dùng chung và CompositionLocal
├── Api33GlassShader.kt       # RuntimeShader/AGSL, chỉ tạo trên API 33+
├── ModifierLiquidGlass.kt    # Modifier.liquidGlass(shape, blurRadius, refraction, ...)
└── GlassPerformanceManager.kt# Đề xuất quality, DataStore, FPS, tilt và vòng đời
```

Các màn hình hiện tại là XML/View. Bảng điều khiển Liquid Glass nằm bên trong `Settings → Trình khởi chạy` qua một `ComposeView`; hàng riêng ở Settings hub, trang `Tấm kính`/`Khúc xạ GPU` và renderer View/Canvas cũ đã bị gỡ. Preview mới dùng modifier Compose, chụp một lần riêng `ImageView` wallpaper nền (tối đa cạnh 1280 px) làm nguồn backdrop và chỉ làm mới offset khi cuộn; không chụp toàn bộ View tree. Nếu nền là video `SurfaceView`/texture hoặc chưa có ảnh nền, preview dùng fallback tint. Các card Màn hình chính và các màn View cũ chưa được di trú ở bước này, nên bật preview chưa biến toàn launcher thành kính.

## Phiên bản dependency

- Kotlin Compose compiler plugin: `2.2.10` (đồng bộ với phiên bản Kotlin plugin Compose đã dùng trong nhánh này trước khi gỡ renderer cũ).
- Compose BOM: `2024.09.03`.
- Material3 được version hóa bởi BOM; không khai báo phiên bản tách rời.
- Preferences DataStore: `1.2.1` đã có trong module.
- minSdk, targetSdk, compileSdk, AGP và Gradle không đổi.

## Hợp đồng của modifier

`Modifier.liquidGlass(shape, blurRadius, refraction, tint, highlightIntensity, quality)` lấy ảnh nền từ `LocalGlassBackdrop`. Host phải cung cấp **một bitmap chung** theo tọa độ root; không có capture backdrop tự động ở modifier. `createPreblurredGlassBitmap` tạo ảnh low-quality một lần trên dispatcher nền; host cần cache kết quả theo `frameId` và giải phóng bitmap cũ.

- HIGH: API 33+, RuntimeShader AGSL với sample blur 9 điểm, refraction viền và highlight theo `GlassTilt`.
- MEDIUM: API 31–32 (hoặc fallback khi HIGH không khả dụng), RenderEffect blur trên shader của backdrop và highlight tĩnh.
- LOW: API dưới 31 hoặc thiết bị yếu, bitmap downsampled/đã làm mềm + tint/gradient; không RuntimeShader, không RenderEffect.

## AGSL và ý nghĩa uniform

Shader HIGH có hai `RuntimeShader`: `LENS_SHADER` vẽ nền khúc xạ/làm mềm, `HIGHLIGHT_SHADER` vẽ phản sáng. Lens áp kernel 9 mẫu có trọng số (tổng bằng 1), tính signed-distance của rounded rectangle, tạo normal ở mép, tách nhẹ kênh đỏ/xanh rồi trộn tint.

| Uniform | Mục đích |
|---|---|
| `content` | BitmapShader backdrop chung; không chụp lại từng pane. |
| `size` | Kích thước pane cục bộ, pixel. |
| `offset` | Offset cục bộ bổ sung; hiện truyền `(0, 0)` vì tọa độ đã quy về pane. |
| `cornerRadii` | Bốn bán kính bo góc theo thứ tự top-left, top-right, bottom-right, bottom-left. |
| `blurRadius` | Bán kính lệch mẫu của kernel 9 điểm, giới hạn 0–64 px. |
| `refractionHeight` | Chiều sâu dải mép, hiện 18 px. |
| `refractionAmount` | Độ dời theo pháp tuyến; tạo lõm/khúc xạ viền, giới hạn theo tham số modifier. |
| `chromaticAberration` | Khoảng lệch kênh màu đỏ/xanh ở mép, hiện 0.025. |
| `tint` | Màu và alpha phủ lên ảnh nền trước khi vẽ nội dung sắc nét. |
| `angle` | Hướng gradient phản sáng; được suy ra từ `GlassTilt`. |
| `falloff` | Độ tập trung của phản sáng theo normal. |
| `color` | Màu/alpha phản sáng theo `highlightIntensity`. |

Ví dụ API tại host Compose mới: `Modifier.liquidGlass(shape = RoundedCornerShape(24.dp), quality = GlassQuality.HIGH)`. Đây chỉ là core modifier; chưa thêm màn hình, host hay màn cài đặt.

## Giới hạn đã biết

Compose không cung cấp backdrop blur native để một node đọc tùy ý các sibling đã vẽ trước đó. `RenderEffect` chỉ áp dụng lên nguồn vẽ được gắn vào effect, không tự chụp toàn bộ View tree. Vì vậy core nhận ảnh nền dùng chung qua CompositionLocal; bước tích hợp sau phải chọn nguồn ảnh (wallpaper/panorama/screenshot/gradient) và cập nhật cache khi nguồn thay đổi. Screenshot `SurfaceView`/video có thể không đọc được bằng `View.draw()`; cần nguồn video/wallpaper riêng hoặc chấp nhận fallback.

Android không có API công khai phổ quát để process thường đọc model GPU đang hoạt động. Manager nhận giá trị GPU tùy chọn từ renderer nếu có; mặc định đề xuất quality bằng API, RAM và refresh rate. `Choreographer` đo nhịp frame của cửa sổ, không phải GPU utilization. Chế độ mặc định là mức đề xuất cố định (không tự hạ); người dùng phải chọn `AUTO` để bật tự hạ chất lượng và khi đó mới lên lịch lấy mẫu FPS. Game đang chạy hoặc host ở nền thì dừng lấy mẫu và cảm biến.

`GlassPerformanceManager.downgrades` phát event để màn hình tích hợp hiển thị Snackbar/notification; chưa có UI host ở bước 1–2. `bindLifecycle()` và `setGameRunning()` cung cấp các hook; ghép vào `BaseActivity`/`GameService` thuộc bước tích hợp và tắt hiệu ứng khi game chạy ở bước 5.
