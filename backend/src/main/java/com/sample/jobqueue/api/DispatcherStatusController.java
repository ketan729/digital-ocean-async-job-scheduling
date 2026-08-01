package com.sample.jobqueue.api;

import com.sample.jobqueue.dispatch.Dispatcher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/dispatcher")
public class DispatcherStatusController {

    private final ObjectProvider<Dispatcher> dispatcher;

    public DispatcherStatusController(ObjectProvider<Dispatcher> dispatcher) {
        this.dispatcher = dispatcher;
    }

    @GetMapping
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        Dispatcher d = dispatcher.getIfAvailable();
        body.put("enabled", d != null);
        if (d != null) {
            Instant last = d.getLastTickAt();
            body.put("lastTickAt", last);
            body.put("tickCount", d.getTickCount());
        } else {
            body.put("lastTickAt", null);
            body.put("tickCount", 0);
        }
        return body;
    }
}
