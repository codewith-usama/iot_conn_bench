package e8.a.stub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StubDemoTest {
    @Test fun notConnectedBeforeConnect() = assertEquals(StubError.NOT_CONNECTED, StubDemo().readState().error)

    @Test fun writeThenRead() {
        val d = StubDemo().apply { connect() }
        assertTrue(d.writeState(1).success)
        assertEquals(1L, d.readState().value)
    }
}
