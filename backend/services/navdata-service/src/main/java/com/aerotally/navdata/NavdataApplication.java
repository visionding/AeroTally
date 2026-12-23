package com.aerotally.navdata;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.aerotally.navdata.domain.mapper")
public class NavdataApplication {

    public static void main(String[] args) {
        SpringApplication.run(NavdataApplication.class, args);
    }
}
