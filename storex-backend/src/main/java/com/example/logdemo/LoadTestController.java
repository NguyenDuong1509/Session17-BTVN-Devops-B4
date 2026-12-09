package com.example.logdemo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Gia lap dot Sale: 1 request sinh ra rat nhieu log.
 * Tra ve thoi gian xu ly de thay request co bi block boi viec gui log hay khong.
 * Vi du: GET /api/load?lines=10000
 */
@RestController
public class LoadTestController {

    private static final Logger log = LoggerFactory.getLogger(LoadTestController.class);

    @GetMapping("/api/load")
    public Map<String, Object> load(@RequestParam(defaultValue = "10000") int lines) {
        long start = System.nanoTime();
        for (int i = 1; i <= lines; i++) {
            log.info("Sale order event #{} - user dat hang thanh cong", i);
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        return Map.of("lines", lines, "elapsedMs", elapsedMs);
    }
}
