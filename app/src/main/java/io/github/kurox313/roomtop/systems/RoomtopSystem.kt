package io.github.kurox313.roomtop.systems

import com.meta.spatial.core.SystemBase

/** One lightweight system that drives Roomtop's per-frame work. Each part throttles itself. */
class RoomtopSystem(private val onFrame: (nowNs: Long) -> Unit) : SystemBase() {
    override fun execute() {
        onFrame(System.nanoTime())
    }
}
