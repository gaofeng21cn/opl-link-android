package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import java.io.Closeable

internal interface LinkRoute : Closeable {
    fun call(params: JsonValue): JsonValue
    fun evidence(): RemoteTransportEvidence?
}
