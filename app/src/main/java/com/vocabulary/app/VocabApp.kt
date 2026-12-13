package com.vocabulary.app

import android.app.Application
import com.vocabulary.app.data.db.VocabDatabase

class VocabApp : Application() {

    val database: VocabDatabase by lazy { VocabDatabase.get(this) }
}
