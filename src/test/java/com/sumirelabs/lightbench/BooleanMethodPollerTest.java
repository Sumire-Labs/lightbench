package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationTargetException;
import org.junit.jupiter.api.Test;

class BooleanMethodPollerTest {
    public static final class Source {
        boolean pending;
        int reads;

        public boolean pending() {
            reads++;
            return pending;
        }

        public int invalidGetter() {
            return 1;
        }

        public boolean invalidArguments(int ignored) {
            return false;
        }

        public boolean failing() {
            throw new IllegalStateException("worker failure");
        }
    }

    @Test
    void observesEachLiveTransitionOnTheBoundReceiver() throws Exception {
        Source source = new Source();
        BooleanMethodPoller poller = new BooleanMethodPoller(source, Source.class.getMethod("pending"));
        assertFalse(poller.read());
        source.pending = true;
        assertTrue(poller.read());
        source.pending = false;
        assertFalse(poller.read());
        assertEquals(3, source.reads);
    }

    @Test
    void preservesInvocationFailureInsteadOfReportingFalseCompletion() throws Exception {
        BooleanMethodPoller poller = new BooleanMethodPoller(new Source(), Source.class.getMethod("failing"));
        InvocationTargetException failure = assertThrows(InvocationTargetException.class, poller::read);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertEquals("worker failure", failure.getCause().getMessage());
    }

    @Test
    void rejectsAnIncompatibleGetterAtBindingTime() throws Exception {
        assertThrows(
                IllegalArgumentException.class,
                () -> new BooleanMethodPoller(new Source(), Source.class.getMethod("invalidGetter")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new BooleanMethodPoller(new Source(), Source.class.getMethod("invalidArguments", int.class)));
    }
}
