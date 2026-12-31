package com.rflab.radio.core

/** The parts of the app meet here. Everything in this file is plain Kotlin, so each part can be tested without a phone or a radio. */

/** What a receiver is told. There is no amplifier and no antenna power in here on purpose: both always stay off. */
data class RadioConfig(val freqHz: Long, val rateHz: Int = 2_000_000, val lnaDb: Int = 16, val vgaDb: Int = 20)

/** Which board answered. [serial] is the whole USB serial number, or "" when it isn't known. */
data class BoardInfo(val name: String, val serial: String, val firmware: String)

/** How a run of a radio ended. */
sealed class End {
    /** stop() was called. */
    data object Stopped : End()
    /** It was pulled out, or stopped answering. Worth trying again. */
    data class Gone(val why: String) : End()
    /** It can't work like this, and trying again won't help. [why] is a sentence for the person. */
    data class Refused(val why: String) : End()
}

/** Called on the radio's own thread. Must return fast: a late return loses samples. */
interface IqListener {
    fun onStart(board: BoardInfo, config: RadioConfig)
    /** [len] bytes of signed 8-bit I, Q, I, Q. [data] is used again for the next call, so copy what is kept. [nanos]: System.nanoTime() when they arrived. */
    fun onIq(data: ByteArray, len: Int, nanos: Long)
    /** The board's own count of times it had to throw samples away since onStart, and the longest such stretch in samples. Called about once
     *  a second, also when nothing was lost. Never called when the board's firmware is too old to count. */
    fun onLosses(times: Int, longestSamples: Long)
}

/** One HackRF. A new object for every run. */
interface IqRadio {
    /** Blocks until it ends. */
    fun run(config: RadioConfig, listener: IqListener): End
    /** From any thread, any number of times, also before run(). */
    fun stop()
}

/** Something the Marauder heard. [name] is "" for a network that hides it. */
data class Heard(val address: String, val name: String, val dbm: Int, val channel: Int)

interface BoardListener {
    fun onReady(version: String)
    fun onHeard(h: Heard)
    /** Any line came from the board. Used to tell that it is still alive. */
    fun onAlive()
}

/** The Marauder. A new object for every run. It only ever listens. */
interface ListeningBoard {
    fun run(listener: BoardListener): End
    fun stop()
}

/** One GPS fix. [wallMs] is milliseconds since 1970, [nanos] System.nanoTime() of the same moment. */
data class Fix(val lat: Double, val lon: Double, val accuracyM: Float, val wallMs: Long, val nanos: Long)

/** The [IqRecorder.problem] that is about how full the phone is, not about how well it keeps up. */
const val PHONE_FULL = "Saving stopped because the phone has less than 2 GB free."

/** Takes samples off the radio's thread and writes them. Made once per test, and told about every start and end of the radio. */
interface IqRecorder : IqListener {
    /** The radio ended. Finishes the file being written. */
    fun onEnd(early: Boolean)
    fun onFix(fix: Fix)
    /** Bytes that arrived but had to be dropped because storage was too slow, and bytes written, since this recorder was made. */
    val droppedBytes: Long
    val writtenBytes: Long
    /** A sentence when saving stopped for good, such as a full phone, or null. */
    val problem: String?
    /** Finishes everything and waits for it. */
    fun close()
}
