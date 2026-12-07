package e8.b

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** E8 checklist F1-F4 (naive failover) for variant (b). */
class FailoverTest {
    @Test fun movesToNextPathAfterFailure() = assertEquals(Path.MQTT, Wire.nextPath(Path.BLE, setOf(Path.BLE, Path.MQTT, Path.MATTER)))

    @Test fun skipsPathThatIsDown() = assertEquals(Path.MATTER, Wire.nextPath(Path.BLE, setOf(Path.BLE, Path.MATTER)))

    @Test fun staysWhenOnlyFailedPathIsUp() = assertEquals(Path.BLE, Wire.nextPath(Path.BLE, setOf(Path.BLE)))

    @Test fun staysAfterOneFailure() = assertEquals(Path.BLE to 1, Wire.afterOutcome(Path.BLE, false, 0, setOf(Path.BLE, Path.MQTT)))

    @Test fun switchesAfterTwoFailures() = assertEquals(Path.MQTT to 0, Wire.afterOutcome(Path.BLE, false, 1, setOf(Path.BLE, Path.MQTT)))

    @Test fun successResetsCount() = assertEquals(Path.BLE to 0, Wire.afterOutcome(Path.BLE, true, 1, setOf(Path.BLE, Path.MQTT)))

    @Test fun noPathWhenNothingIsUp() = assertNull(Wire.nextPath(Path.MQTT, emptySet()))
}
