# Bài làm CinemaBox – Database + Backend

Họ tên: Nguyễn Lê Vũ
Mã sinh viên: N24DTCN094
Lớp: HCM-KS24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/rooms/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Chọn cách khóa bi quan (Pessimistic Lock) bằng `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `ShowtimeRepository.findByIdForUpdate` khi đọc suất chiếu trong `@Transactional`. Cách này buộc các request cùng đặt một suất chiếu xếp hàng tuần tự ở mức dòng trong CSDL nên luôn đọc được số ghế mới nhất, không bị bán âm ghế và không từ chối nhầm khi còn đủ ghế (khác với Optimistic Lock dễ văng lỗi tranh chấp nếu không retry), đồng thời vẫn cho phép các suất khác nhau chạy song song. Ngoài ra trong `schema.sql` đã thêm ràng buộc `CHECK (available_seats >= 0)`. Đã kiểm chứng bằng test đa luồng `datVeDongThoiLanThanhToanLoi` trong `BookingTest` (11 luồng bắn đồng thời qua `TestRestTemplate`).

### Cách bạn hoàn tác khi thanh toán lỗi

Phương thức `BookingService.book` được bọc trong `@Transactional`. Vì `PaymentFailedException` kế thừa `RuntimeException`, khi `PaymentGateway.charge(...)` từ chối giao dịch (vượt 1.000.000 đồng) và ném ngoại lệ, Spring tự động rollback toàn bộ transaction (không trừ `available_seats`, không lưu dòng `bookings`), đồng thời `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402 PAYMENT_FAILED`. Đã kiểm chứng bằng test `thanhToanBiTuChoiHoanTacDuLieu`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- Lớp `Pha1Test`:
  - `xemPhongChieu`: kiểm tra `GET /api/rooms/{id}` trả về 200 và 404 khi id không tồn tại.
  - `taoVaXemKhachHang`: kiểm tra `POST /api/customers` (trim `fullName`, mặc định `STANDARD`), trùng email trả 409 `CONFLICT`, và `GET /api/customers/{id}`.
  - `kiemTraLoiKhachHang`: kiểm tra validation trả 400 `VALIDATION_FAILED` kèm `details`, và tham số `page`/`size` sai trả 400 `BAD_REQUEST`.
- Lớp `BookingTest`:
  - `datVeThanhCongVaGiamGiaGold`: kiểm tra `POST /api/bookings` trả 201, tính đúng tiền cho khách `STANDARD` và giảm 20% cho khách `GOLD`, trừ đúng `available_seats`.
  - `thanhToanBiTuChoiHoanTacDuLieu`: kiểm tra khi tổng tiền vượt 1.000.000 đồng thì trả 402 `PAYMENT_FAILED`, `available_seats` giữ nguyên và không lưu booking mới.
  - `kiemTraLoiDatVeVaHuyVe`: kiểm tra `quantity` ngoài 1–6 trả 400, thiếu ghế trả 409 `NOT_ENOUGH_SEATS`, `POST /api/bookings/{id}/cancel` chuyển `CANCELLED` và trả lại ghế, hủy lại lần 2 trả 409 `INVALID_STATE`.
  - `datVeDongThoiLanThanhToanLoi`: bắn 11 luồng đồng thời (8 luồng hợp lệ 2 vé và 3 luồng vượt hạn mức 5 vé) vào suất chiếu 10 ghế, kiểm chứng bán đúng 5 lượt (10 ghế), không âm ghế và không phát sinh lỗi 500.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Phân tích yêu cầu Pha 2 và chọn cách chống bán vượt ghế khi nhiều người đặt cùng lúc | Dùng Pessimistic Lock (`LockModeType.PESSIMISTIC_WRITE`) thay vì Optimistic Lock để tránh từ chối nhầm | Giữ, vì đơn giản, không cần viết vòng lặp retry và `application.properties` đã có sẵn `LOCK_TIMEOUT=10000`. Đã kiểm chứng bằng `BookingTest.datVeDongThoiLanThanhToanLoi`. |
| 2 | Cách xử lý lỗi `402 PAYMENT_FAILED`, `409 NOT_ENOUGH_SEATS`, `409 INVALID_STATE` | Tạo `NotEnoughSeatsException`, `InvalidStateException` và thêm handler vào `GlobalExceptionHandler` | Giữ, vì khớp với cách tổ chức sẵn có của `ResourceNotFoundException` và trả đúng cấu trúc `ApiError`. |
| 3 | Viết test kiểm chứng hoàn tác khi thanh toán lỗi và chạy đồng thời | Dùng `MockMvc` với `@Transactional` | Sửa sang `TestRestTemplate` với `WebEnvironment.RANDOM_PORT` + `ExecutorService` + `CountDownLatch`, vì `@Transactional` trên test khiến các luồng con không thấy dữ liệu chưa commit. Đã chạy `./gradlew.bat test` xanh. |
