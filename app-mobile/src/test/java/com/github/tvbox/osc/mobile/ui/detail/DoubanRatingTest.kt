package com.github.tvbox.osc.mobile.ui.detail

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoubanRatingTest {
    @Test fun searchMovieShapeMatchesTitleAndYear() {
        val json = JSONObject(
            """{"subjects":[
                {"title":"同名剧","year":"2010","rating":{"value":6.1,"count":100}},
                {"title":"同名剧","year":"2024","rating":{"value":8.5,"count":200}}
            ]}""",
        )
        assertEquals(8.5, parseDoubanRating(json, "同名剧", 2024)!!, 0.001)
    }

    @Test fun searchSubjectsTargetShapeMatches() {
        val json = JSONObject(
            """{"subjects":{"items":[
                {"target_type":"tv","target":{"title":"山海情","year":"2021","rating":{"value":9.2,"count":300}}}
            ]}}""",
        )
        assertEquals(9.2, parseDoubanRating(json, "山海情", 2021)!!, 0.001)
    }

    @Test fun wrongYearOrTitleReturnsNull() {
        val json = JSONObject(
            """{"subjects":[{"title":"别的剧","year":"2024","rating":{"value":8.0}}]}""",
        )
        assertNull(parseDoubanRating(json, "同名剧", 2024))
        val wrongYear = JSONObject(
            """{"subjects":[{"title":"同名剧","year":"2010","rating":{"value":8.0}}]}""",
        )
        assertNull(parseDoubanRating(wrongYear, "同名剧", 2024))
    }

    @Test fun cleanTitleRemovesQualityAndYearTags() {
        assertEquals("山海情", cleanDoubanTitle("【4K】山海情 (2021)"))
    }
}
