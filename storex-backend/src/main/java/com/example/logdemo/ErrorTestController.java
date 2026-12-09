package com.example.logdemo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/test")
public class ErrorTestController {

    private static final Logger log = LoggerFactory.getLogger(ErrorTestController.class);

    /** Log INFO binh thuong. */
    @GetMapping("/hello")
    public String hello() {
        log.info("Goi API hello thanh cong");
        return "Hello";
    }

    /**
     * Co tinh gay loi de kiem tra stack trace nhieu dong
     * duoc dua vao field "stack_trace" cua JSON (nam tren 1 dong).
     */
    @GetMapping("/error/{orderId}")
    public ResponseEntity<String> error(@PathVariable String orderId) {
        try {
            processOrder(orderId);
            return ResponseEntity.ok("OK");
        } catch (Exception e) {
            log.error("Xu ly don hang {} that bai", orderId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Loi khi xu ly don hang " + orderId + ": " + e.getMessage());
        }
    }

    private void processOrder(String orderId) {
        try {
            Integer.parseInt(orderId);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Ma don hang khong hop le: " + orderId, e);
        }
        int quantity = 0;
        int price = 100 / quantity; // ArithmeticException
    }
}
