package com.lucky.multilock

/** Camera, picker ya settings kholne se pehle suppress = true karo, taaki app auto-lock na ho. */
object RelockGuard {
    @Volatile
    var suppress = false
}
