package com.nectar.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuditLogCanonicalizationTest {

    @Test
    void canonicalizesNestedObjectsWithoutChangingArrayOrder() {
        String first = AuditLogService.canonicalizeJson(
                "{\"z\":1,\"details\":{\"y\":true,\"x\":\"value\"},\"items\":[2,1]}"
        );
        String reordered = AuditLogService.canonicalizeJson(
                "{ \"items\" : [2, 1], \"details\" : { \"x\" : \"value\", \"y\" : true }, \"z\" : 1 }"
        );
        String differentArrayOrder = AuditLogService.canonicalizeJson(
                "{\"items\":[1,2],\"details\":{\"x\":\"value\",\"y\":true},\"z\":1}"
        );

        assertEquals(first, reordered);
        assertNotEquals(first, differentArrayOrder);
    }

    @Test
    void rejectsMalformedAuditJsonInsteadOfHashingRawText() {
        assertThrows(IllegalArgumentException.class,
                () -> AuditLogService.canonicalizeJson("{not-json}"));
    }
}
