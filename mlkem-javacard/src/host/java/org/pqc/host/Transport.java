package org.pqc.host;

/** Sends one command APDU and returns the response data followed by SW1 SW2. */
public interface Transport extends AutoCloseable {
    byte[] transmit(byte[] command) throws Exception;

    @Override
    default void close() throws Exception {
    }
}
