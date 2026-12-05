package me.nanova.subspace.domain.repo

import java.io.IOException

class SessionLoginException(message: String, cause: IOException? = null) :
    IOException(message, cause)
