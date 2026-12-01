package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import vn.rikkei.cinemabox.booking.BookingRequest;
import vn.rikkei.cinemabox.booking.BookingResponse;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.common.ApiError;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private BookingRepository bookingRepository;

    private Showtime taoSuatChieu(long price, int availableSeats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 20, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        return showtimeRepository.save(s);
    }

    @Test
    void datVeThanhCongVaGiamGiaGold() {
        Showtime st = taoSuatChieu(100_000L, 10);

        ResponseEntity<BookingResponse> resGold = rest.postForEntity(
                "/api/bookings", new BookingRequest(1L, st.getId(), 2), BookingResponse.class);
        assertEquals(HttpStatus.CREATED, resGold.getStatusCode());
        assertNotNull(resGold.getBody());
        assertEquals(160_000L, resGold.getBody().totalAmount());
        assertEquals("CONFIRMED", resGold.getBody().status());
        assertNotNull(resGold.getBody().paymentRef());

        ResponseEntity<BookingResponse> resStd = rest.postForEntity(
                "/api/bookings", new BookingRequest(2L, st.getId(), 3), BookingResponse.class);
        assertEquals(HttpStatus.CREATED, resStd.getStatusCode());
        assertEquals(300_000L, resStd.getBody().totalAmount());

        Showtime updated = showtimeRepository.findById(st.getId()).orElseThrow();
        assertEquals(5, updated.getAvailableSeats());
    }

    @Test
    void thanhToanBiTuChoiHoanTacDuLieu() {
        Showtime st = taoSuatChieu(300_000L, 10);
        long bookingsBefore = bookingRepository.count();

        ResponseEntity<ApiError> res = rest.postForEntity(
                "/api/bookings", new BookingRequest(2L, st.getId(), 4), ApiError.class);

        assertEquals(HttpStatus.PAYMENT_REQUIRED, res.getStatusCode());
        assertEquals("PAYMENT_FAILED", res.getBody().error());

        Showtime after = showtimeRepository.findById(st.getId()).orElseThrow();
        assertEquals(10, after.getAvailableSeats());
        assertEquals(bookingsBefore, bookingRepository.count());
    }

    @Test
    void kiemTraLoiDatVeVaHuyVe() {
        Showtime st = taoSuatChieu(100_000L, 2);

        ResponseEntity<ApiError> badQty = rest.postForEntity(
                "/api/bookings", new BookingRequest(2L, st.getId(), 7), ApiError.class);
        assertEquals(HttpStatus.BAD_REQUEST, badQty.getStatusCode());
        assertEquals("VALIDATION_FAILED", badQty.getBody().error());

        ResponseEntity<ApiError> notEnough = rest.postForEntity(
                "/api/bookings", new BookingRequest(2L, st.getId(), 3), ApiError.class);
        assertEquals(HttpStatus.CONFLICT, notEnough.getStatusCode());
        assertEquals("NOT_ENOUGH_SEATS", notEnough.getBody().error());

        ResponseEntity<BookingResponse> created = rest.postForEntity(
                "/api/bookings", new BookingRequest(2L, st.getId(), 2), BookingResponse.class);
        Long bookingId = created.getBody().id();

        ResponseEntity<BookingResponse> cancelled = rest.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, BookingResponse.class);
        assertEquals(HttpStatus.OK, cancelled.getStatusCode());
        assertEquals("CANCELLED", cancelled.getBody().status());
        assertEquals(2, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());

        ResponseEntity<ApiError> cancelAgain = rest.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, ApiError.class);
        assertEquals(HttpStatus.CONFLICT, cancelAgain.getStatusCode());
        assertEquals("INVALID_STATE", cancelAgain.getBody().error());
    }

    @Test
    void datVeDongThoiLanThanhToanLoi() throws Exception {
        Showtime st = taoSuatChieu(250_000L, 10);
        int totalThreads = 11;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < 8; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return rest.postForEntity("/api/bookings", new BookingRequest(2L, st.getId(), 2), String.class);
            }));
        }
        for (int i = 0; i < 3; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return rest.postForEntity("/api/bookings", new BookingRequest(2L, st.getId(), 5), String.class);
            }));
        }

        ready.await();
        start.countDown();

        int successCount = 0;
        int notEnoughCount = 0;
        int paymentFailedCount = 0;

        for (Future<ResponseEntity<String>> f : futures) {
            HttpStatus status = HttpStatus.valueOf(f.get().getStatusCode().value());
            if (status == HttpStatus.CREATED) {
                successCount++;
            } else if (status == HttpStatus.CONFLICT) {
                notEnoughCount++;
            } else if (status == HttpStatus.PAYMENT_REQUIRED) {
                paymentFailedCount++;
            }
        }
        pool.shutdown();

        assertEquals(5, successCount);
        assertEquals(totalThreads, successCount + notEnoughCount + paymentFailedCount);

        Showtime after = showtimeRepository.findById(st.getId()).orElseThrow();
        assertTrue(after.getAvailableSeats() >= 0);
        assertEquals(0, after.getAvailableSeats());
    }
}
