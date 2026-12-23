package com.brownllama.continuum.prediction

/** A word for a next-word network to learn ([NextWordNet.learn]): [key], typed after the words [before] it in its sentence. */
class NetLesson(val net: NextWordNet, val before: List<String>, val key: String)
