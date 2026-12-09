package com.github.mytv.bv.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PbpApiTest {
    @Test
    fun parsesOfficialPbpModule() {
        val body = """
            {"modules":[
              {"name":"like","params":{"data":{"count":1}}},
              {"name":"pbp","version":"3.6.2","script_src":"//i0.hdslb.com/bfs/static/pbp/pbp-3.6.2.min.js",
               "params":{"data":{
                 "events":{"default":[0,70863.5,195880.5,122726,24387.5]},
                 "tagstr":"version_&pbphide_0&group_eg",
                 "step_sec":15,
                 "debug":"{\"event_count\":1674894,\"max_time\":1454,\"total_dm\":3600}"
               }}}
            ]}
        """.trimIndent()

        val payload = parsePbpCurve(body)
        assertEquals(5, payload?.samples?.size)
        assertEquals(195880.5, payload?.samples?.get(2))
        assertEquals(15.0, payload?.stepSec)
        // 5 点 × 15s = 75s
        assertEquals(75_000L, payload?.spanMs)
    }

    @Test
    fun parsesRealOfficialResponse() {
        // 2026-12-09 实测响应（BV1UikpzNEa7 / aid 与 cid 对应分 P，片长 1454s）
        val body = """{"modules":[{"name":"pbp","version":"3.6.2","script_src":"//i0.hdslb.com/bfs/static/pbp/pbp-3.6.2.min.js","load_mode":"pbp","params":{"data":{"events":{"default":[0,70863.5,195880.5,122726,24387.5,23094,177942,118390,90475,273078,18718,213132,12409.5,43531,11429.5,23924,25202,17058,10040,11210,35518,10764,9702,10200,48052,25532,15799,13636.5,12204.5,9709.5,12004.5,28738.5,42235.5,10792.5,7983.5,9513,22562,47730,24937.5,19336,8912,21310,8299,7973,24342,75417,21261,12484,43692,82510,12340,34370,147906,258516,14371,25012,8716,11735,34558,132595,24933,28674,17219,44615,25017,11739.5,10784.5,12761,12315,6942.5,8347.5,8677,8682,9159.5,13494.5,12823.5,128532,126408,28128,32167,11994.5,10022.5,9883.5,13124.5,706342,277146,40560,10323,11392,31557,18909.5,17746,62802,49489.5,15564.5,13487.5,21282.5]},"tagstr":"version_&pbphide_0&group_eg&pbphide_0&client_&innersign_0&nocheck_0","step_sec":15,"debug":"{\"event_count\":1674894,\"max_time\":1454,\"total_dm\":3600,\"zero_points_ratio\":0}"}}}]}"""

        val payload = parsePbpCurve(body)
        assertEquals(97, payload?.samples?.size)
        assertEquals(15.0, payload?.stepSec)
        // 97 × 15s = 1455s，与片长 1454s 只差 1s
        assertEquals(1_455_000L, payload?.spanMs)
    }

    @Test
    fun returnsNullWhenEndpointHasNoData() {
        // 新视频常见：模块在，但 events 为空、step_sec 为 0
        val body = """
            {"modules":[{"name":"pbp","params":{"data":{
              "events":{"default":[]},
              "debug":"{\"err_id\":3,\"err_msg\":\"not enough dm:0\"}",
              "step_sec":0
            }}}]}
        """.trimIndent()
        assertNull(parsePbpCurve(body))
    }

    @Test
    fun returnsNullWhenModuleIsMissingOrMalformed() {
        assertNull(parsePbpCurve("""{"modules":[{"name":"like","params":{"data":{}}}]}"""))
        assertNull(parsePbpCurve("""{"modules":[]}"""))
        assertNull(parsePbpCurve("not json"))
        assertNull(parsePbpCurve("""{"modules":[{"name":"pbp"}]}"""))
    }
}
