package com.urbanmove.profiles;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ProfilesServiceApplicationTests {

    @Test
    void contextLoads() {
    }
}
