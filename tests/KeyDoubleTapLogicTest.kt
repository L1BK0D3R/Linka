package com.han.linka

fun main() {
    check(!KeyDoubleTapLogic.shouldSwap(false, true, true, true)) {
        "English double-tap must repeat the base character, never insert an alternate"
    }
    check(!KeyDoubleTapLogic.shouldSwap(false, true, false, true))
    check(!KeyDoubleTapLogic.shouldSwap(false, true, true, false))
    check(KeyDoubleTapLogic.shouldSwap(true, true, true, true)) {
        "Myanmar sign double-tap swapping must remain enabled"
    }
    check(!KeyDoubleTapLogic.shouldSwap(true, false, true, true))
    check(!KeyDoubleTapLogic.shouldSwap(true, true, false, true))
    check(!KeyDoubleTapLogic.shouldSwap(true, true, true, false))
    println("KeyDoubleTapLogic: 7/7 passed")
}
