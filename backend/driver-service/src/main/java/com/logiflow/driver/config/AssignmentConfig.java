package com.logiflow.driver.config;

import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.domain.service.assignment.InsertionDriverSelection;
import com.logiflow.driver.domain.service.planning.TravelEstimator;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class AssignmentConfig {

    @Bean
    public DriverSelection driverSelection(TravelEstimator travelEstimator) {
        return new InsertionDriverSelection(travelEstimator);
    }
}
