package com.example.live

import org.junit.Assert.*
import org.junit.Test

class PortraitReferenceTest {
    private val margins=listOf(.32f,.12f,0f)
    @Test fun emptyDetectionHasNoReference() {
        assertNull(PortraitReference.findSingle<Int>(margins,{ emptyList() },{ error("No face") }))
    }
    @Test fun ambiguousPortraitCannotFallThroughToOneFace() {
        var count=0
        assertNull(PortraitReference.findSingle(margins,{
            if(++count==1) listOf(1,2) else listOf(1)
        },{ floatArrayOf(1f) }))
        assertEquals(1,count)
    }
    @Test fun recoversAfterMissingFaceAndMissingLandmarks() {
        var count=0
        val sample=floatArrayOf(1f)
        val actual=PortraitReference.findSingle(margins,{
            count++
            if(count==1) emptyList() else listOf(count)
        },{ if(it==3) sample else null })
        assertSame(sample,actual)
    }
    @Test fun missingPortraitFailsClosed() {
        assertNull(PortraitReference.read(null))
        assertNull(PortraitReference.read(byteArrayOf()))
    }
}
