package my.um.fop.exception;

/**
 * AI harness failure: the Pi CLI agent / ILMU API is unconfigured, unreachable,
 * timed out, or returned an error. There is deliberately NO deterministic offline
 * fallback — callers must surface this failure instead of a fabricated answer.
 *
 * <p><b>When thrown:</b> {@code my.um.fop.ai.PiHarnessService#chatInternal} throws it when
 * {@code ILMU_API_KEY} is missing/blank (status 503), and
 * {@code my.um.fop.ai.PiHarnessService#runPiProcess} throws it when the Pi process times out,
 * exits non-zero, returns an API/quota/auth error, produces empty output, cannot be spawned
 * (Pi CLI absent), or is interrupted (status 502).</p>
 *
 * <p><b>Where caught:</b> {@code my.um.fop.http.AiChatHandler} catches it for both
 * {@code POST /api/ai/chat} and {@code POST /api/ai/chat/stream}, returning the exception
 * JSON {@code {"error":"AIServiceException","message":"...","timestamp":"..."}} with the
 * carried HTTP status (503 unconfigured / 502 upstream failure). The one-shot
 * {@code my.um.fop.Main --chat} CLI path prints it to stderr and exits with code 2.</p>
 */
public final class AIServiceException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public AIServiceException(int status, String message) {
        super(status, message);
    }

    public AIServiceException(String message) {
        super(503, message);
    }
}
