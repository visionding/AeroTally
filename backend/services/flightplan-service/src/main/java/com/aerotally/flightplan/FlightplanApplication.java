package com.aerotally.flightplan;

import org.springframework.boot.SpringApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.aerotally.flightplan.domain.mapper")
public class FlightplanApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlightplanApplication.class, args);
    }
}
