package kz.rm.bootstrap;

import kz.rm.url.ApiRoutes;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping(ApiRoutes.HEALTH)
    public HealthResponse health() {
        return new HealthResponse("UP", "RM");
    }

    public record HealthResponse(String status, String application) {}
}
