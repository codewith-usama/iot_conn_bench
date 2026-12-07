package e8.a.mqtt

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E8 checklist W1-W5 (wire format) for this variant. */
class MqttWireTest {
    @Test fun encodesWriteWithIdOpAndValue() {
        val o = JSONObject(MqttWire.encode("op-1", "WRITE_STATE", 1L).toString(Charsets.UTF_8))
        assertEquals("op-1", o.getString("id")); assertEquals("WRITE_STATE", o.getString("op")); assertEquals(1L, o.getLong("v"))
    }

    @Test fun encodesReadWithoutValue() {
        val o = JSONObject(MqttWire.encode("op-2", "READ_STATE", null).toString(Charsets.UTF_8))
        assertEquals("READ_STATE", o.getString("op")); assertFalse(o.has("v"))
    }

    @Test fun decodesOkAckWithValue() {
        val ack = MqttWire.decodeAck("""{"id":"op-1","st":"ok","v":1}""".toByteArray())!!
        assertEquals("op-1", ack.first); assertTrue(ack.second); assertEquals(1L, ack.third)
    }

    @Test fun decodesRejectedAck() {
        val ack = MqttWire.decodeAck("""{"id":"op-1","st":"err"}""".toByteArray())!!
        assertFalse(ack.second); assertNull(ack.third)
    }

    @Test fun garbageIsNotAnAck() {
        assertNull(MqttWire.decodeAck("not json".toByteArray()))
    }

    @Test fun encodesToggleWithoutValue() {
        val o = JSONObject(MqttWire.encode("op-3", "TOGGLE_STATE", null).toString(Charsets.UTF_8))
        assertEquals("TOGGLE_STATE", o.getString("op")); assertFalse(o.has("v"))
    }
}
