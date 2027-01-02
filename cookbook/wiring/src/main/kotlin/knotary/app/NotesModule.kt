package knotary.app

import org.koin.core.module.Module
import org.koin.dsl.module

public class AddNote(
    private val repository: NoteRepository,
) {
    public fun add(title: String): String {
        repository.all()
        return title
    }
}

public val notesPresentationModule: Module = module { }
