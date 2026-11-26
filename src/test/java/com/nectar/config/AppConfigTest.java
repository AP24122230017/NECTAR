
package com.nectar.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppConfigTest {

    @Test
    void applicationNameShouldBeNectar() {
        assertEquals("NECTAR", AppConfig.getAppName());
    }

    @Test
    void applicationVersionShouldBeOnePointZero() {
        assertEquals("1.0.0", AppConfig.getAppVersion());
    }

    @Test
    void serverPortShouldBe8080() {
        assertEquals(8080, AppConfig.getServerPort());
    }

    @Test
    void workerThreadsShouldBeTen() {
        assertEquals(10, AppConfig.getWorkerThreads());
    }
}
