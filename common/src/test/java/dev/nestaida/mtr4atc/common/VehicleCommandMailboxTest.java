package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VehicleCommandMailboxTest {
    @Test
    void publishesAndConsumesSignedIntExactlyOnce() {
        var mailbox = new VehicleCommandMailbox(4);
        assertTrue(mailbox.publish("minecraft:overworld", 12, 1, Integer.MIN_VALUE));
        assertEquals(Integer.MIN_VALUE, mailbox.consume("minecraft:overworld", 12));
        assertNull(mailbox.consume("minecraft:overworld", 12));

        assertTrue(mailbox.publish("minecraft:overworld", 12, 2, Integer.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, mailbox.consume("minecraft:overworld", 12));
    }

    @Test
    void newerCommandReplacesOlderPendingCommand() {
        var mailbox = new VehicleCommandMailbox(4);
        assertTrue(mailbox.publish("minecraft:overworld", 12, 1, 100));
        assertTrue(mailbox.publish("minecraft:overworld", 12, 2, -100));
        assertFalse(mailbox.publish("minecraft:overworld", 12, 1, 999));
        assertEquals(-100, mailbox.consume("minecraft:overworld", 12));
    }

    @Test
    void separatesSameRuntimeIdAcrossDimensions() {
        var mailbox = new VehicleCommandMailbox(4);
        assertTrue(mailbox.publish("minecraft:overworld", 12, 1, 10));
        assertTrue(mailbox.publish("minecraft:the_nether", 12, 1, 20));
        assertEquals(10, mailbox.consume("minecraft:overworld", 12));
        assertEquals(20, mailbox.consume("minecraft:the_nether", 12));
    }

    @Test
    void enforcesCapacityButAllowsReplacementOfExistingKey() {
        var mailbox = new VehicleCommandMailbox(1);
        assertTrue(mailbox.publish("minecraft:overworld", 1, 1, 10));
        assertTrue(mailbox.publish("minecraft:overworld", 1, 2, 11));
        assertFalse(mailbox.publish("minecraft:overworld", 2, 1, 20));
        assertEquals(1, mailbox.pendingCount());
        assertEquals(11, mailbox.consume("minecraft:overworld", 1));
    }

    @Test
    void clearRemovesPendingCommands() {
        var mailbox = new VehicleCommandMailbox(2);
        mailbox.publish("minecraft:overworld", 1, 1, 10);
        mailbox.clear();
        assertEquals(0, mailbox.pendingCount());
        assertNull(mailbox.consume("minecraft:overworld", 1));
    }

    @Test
    void removeClearsUnconsumedCommandForDepartedConsist() {
        var mailbox = new VehicleCommandMailbox(2);
        mailbox.publish("minecraft:overworld", 9, 1, 123);
        mailbox.remove("minecraft:overworld", 9);
        assertNull(mailbox.consume("minecraft:overworld", 9));
        assertEquals(0, mailbox.pendingCount());
    }

    @Test
    void rejectsInvalidCapacityAndDimension() {
        assertThrows(IllegalArgumentException.class, () -> new VehicleCommandMailbox(0));
        var mailbox = new VehicleCommandMailbox(1);
        assertThrows(IllegalArgumentException.class, () -> mailbox.publish(" ", 1, 1, 0));
    }
}
