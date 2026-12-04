package com.mosque.crm.waha;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WahaClientTest {

    @Test
    void connectionClosedIsASessionFailureEvenThoughWahaAnswersWith500() {
        String body = "{\"statusCode\":500,\"timestamp\":\"2026-12-04T00:51:55.362Z\","
                + "\"exception\":{\"message\":\"Connection Closed\",\"isServer\":false},"
                + "\"name\":\"Error\",\"stack\":\"Error: Connection Closed\\n at sendRawMessage\"}";

        assertThat(WahaClient.isConnectionFailure(body)).isTrue();
    }

    @Test
    void aRejectedNumberIsNotASessionFailure() {
        String body = "{\"statusCode\":500,\"exception\":{\"message\":\"Invalid chat id\"}}";

        assertThat(WahaClient.isConnectionFailure(body)).isFalse();
    }

    @Test
    void blankErrorBodyIsNotASessionFailure() {
        assertThat(WahaClient.isConnectionFailure(null)).isFalse();
        assertThat(WahaClient.isConnectionFailure("  ")).isFalse();
    }
}
