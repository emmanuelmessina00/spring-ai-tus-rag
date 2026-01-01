package com.example.demo

import org.junit.jupiter.api.Test

class DemoApplicationMainTest {

    @Test
    fun `main runs without throwing`() {
        // This will start the Spring context and immediately return
        main(emptyArray())
    }
}
