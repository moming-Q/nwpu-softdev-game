package com.nwpu.dome.system;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void samePasswordProducesDifferentSaltedHashes() {
        PasswordHasher.HashedPassword first = hasher.hash("Test1234!");
        PasswordHasher.HashedPassword second = hasher.hash("Test1234!");

        assertNotEquals(first.salt(), second.salt());
        assertNotEquals(first.hash(), second.hash());
        assertTrue(hasher.verify("Test1234!", first.hash(), first.salt()));
        assertTrue(hasher.verify("Test1234!", second.hash(), second.salt()));
    }

    @Test
    void wrongPasswordAndMalformedValuesAreRejected() {
        PasswordHasher.HashedPassword hashed = hasher.hash("Correct9");

        assertFalse(hasher.verify("Wrong999", hashed.hash(), hashed.salt()));
        assertFalse(hasher.verify("Correct9", "not-base64", hashed.salt()));
        assertFalse(hasher.verify("Correct9", hashed.hash(), null));
    }
}
