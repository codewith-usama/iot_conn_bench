package e8.a.stub

/** E8 variant (a), fourth path: fixed single-path STUB demo (in-memory device, no transport). */
enum class StubError { NONE, NOT_CONNECTED }

data class StubResult(val success: Boolean, val value: Long?, val rttNs: Long?, val error: StubError)

class StubDemo(private val nowNs: () -> Long = System::nanoTime) {
    private var connected = false
    private var state = 0L

    fun connect(): Boolean { connected = true; return true }

    fun writeState(value: Long): StubResult = op { state = value; null }

    fun readState(): StubResult = op { state }

    fun disconnect() { connected = false }

    private fun op(body: () -> Long?): StubResult {
        if (!connected) return StubResult(false, null, null, StubError.NOT_CONNECTED)
        val t0 = nowNs()
        val v = body()
        return StubResult(true, v, nowNs() - t0, StubError.NONE)
    }
}
