package e8.a.matter

import org.junit.Assert.assertEquals
import org.junit.Test

/** E8 checklist M1 (Matter failure classification) for variant (a). */
class MatterErrorsTest {
    @Test fun timeoutTextIsTimeout() = assertEquals(MatterError.TIMEOUT, MatterErrors.classify(Exception("CHIP Error 0x32: Timeout")))

    @Test fun otherErrorIsRejected() = assertEquals(MatterError.REJECTED, MatterErrors.classify(Exception("IM status UNSUPPORTED_COMMAND")))
}
