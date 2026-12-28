package com.tiagoventura.superbeatmaker

import android.app.Application
import java.util.Locale

class App : Application()

/** Textos em português, com inglês para os restantes idiomas. */
fun tr(pt: String, en: String): String = if (Locale.getDefault().language == "pt") pt else en
