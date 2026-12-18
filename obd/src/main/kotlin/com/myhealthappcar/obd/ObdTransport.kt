package com.myhealthappcar.obd

/**
 * Raw pipe to an ELM327-compatible adapter (Bluetooth, USB, TCP, or the simulator).
 *
 * Contract (source: ELM327 datasheet, https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf,
 * "Communicating with the ELM327", p. 8-9):
 *  - every command sent to the adapter must end with a carriage return (hex 0D);
 *  - the adapter signals "idle, ready for the next command" with the `>` prompt character;
 *  - a response is therefore "all the text received until the `>` prompt".
 *
 * Implementations must not interpret the text: all ELM327 parsing lives in [ObdClient].
 */
public interface ObdTransport {
    /** Opens the underlying connection. */
    public suspend fun open()

    /** Sends [command] (without line terminator); the implementation appends `"\r"`. */
    public suspend fun send(command: String)

    /**
     * Reads everything the adapter prints until the `>` prompt and returns it WITHOUT the prompt.
     *
     * @throws ObdTimeoutException when the prompt does not arrive within [timeoutMs].
     */
    public suspend fun readResponse(timeoutMs: Long): String

    /** Closes the underlying connection. */
    public suspend fun close()
}

/** The adapter did not answer (no `>` prompt) within the allotted time. */
public class ObdTimeoutException(message: String) : Exception(message)

/** The adapter or the vehicle answered something that cannot be used (error text, garbage, unsupported protocol). */
public class ObdProtocolException(message: String) : Exception(message)
