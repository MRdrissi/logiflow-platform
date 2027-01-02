package com.logiflow.tracking.config;

import com.logiflow.tracking.application.live.LiveTracking;
import com.logiflow.tracking.controller.stream.LiveStreams;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Two tasks, so that a slow screen never delays the forecasts.
@Component
@ConditionalOnProperty(name = "logiflow.tracking.enabled", havingValue = "true")
public class LiveSchedule {

    private final LiveTracking tracking;
    private final LiveStreams streams;

    public LiveSchedule(LiveTracking tracking, LiveStreams streams) {
        this.tracking = tracking;
        this.streams = streams;
    }

    @Scheduled(fixedDelayString = "${logiflow.tracking.forecast-interval}")
    public void forecast() {
        tracking.refresh();
    }

    @Scheduled(fixedDelayString = "${logiflow.tracking.broadcast-interval}")
    public void broadcast() {
        streams.broadcast();
    }
}
