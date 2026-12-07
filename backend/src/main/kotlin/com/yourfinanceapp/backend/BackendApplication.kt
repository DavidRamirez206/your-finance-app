package com.yourfinanceapp.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import java.time.Clock

@SpringBootApplication
class BackendApplication {
    /** The server clock: source of `receivedAt` and of the `Server-Time` header (ADR-0004). */
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    runApplication<BackendApplication>(*args)
}
