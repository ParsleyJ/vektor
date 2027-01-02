package knotary.app.di

import knotary.app.AddNote
import knotary.app.NoteRepository
import knotary.app.SqlNoteRepository
import knotary.app.notesPresentationModule
import org.koin.core.module.Module
import org.koin.core.qualifier.Qualifier
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * ## 5. Inter-Supermodule Wiring (DI-Agnostic Local Assembly)
 *
 * ```text
 * :app-<platform> (launcher, where a platform needs one: starts :app and ships no other project
 *   module, SM-01)
 *   └── :app
 * :app (owns top-level routing + composes supermodule root assemblies)
 *   ├── infra-logging      (root assembly wires :out-console → :domain → :in-facade)
 *   ├── infra-navigation   (root assembly wires :out-memory → :domain → :in-facade)
 *   ├── shared-notes       (root assembly wires :out-data → :domain → :in-facade)
 *   ├── feature-list       (root assembly wires :out-notes [*Gateway → shared-notes] → :domain
 *   │                         → :in-presentation)
 *   └── feature-detail     (root assembly wires :out-notes [*Gateway → shared-notes] → :domain
 *                             → :in-presentation)
 * ```
 *
 * Any DI mechanism is valid inside supermodule roots `:X` and `:app` (manual constructor
 * factories as in this starter, compile-time DI, or DI DSL modules) provided DI imports never
 * enter `:domain`, `:in-*`, `:out-*`, or `core-*`, save two places (`LP-06`): the one
 * `koinViewModel` import of a Destination in `:in-presentation`, and an adapter's own `di`
 * package.
 *
 * With Koin, an `:in-*` or `:out-*` module may declare the wiring of its own classes in its
 * package `<module package>.di`. Nothing else in the module imports that package (`FP-04`); the
 * root module includes it beside the wiring of `:domain`.
 *
 * The `di` package holds only these: module values, and qualifiers as values or functions. A
 * function that returns a module, a class or an object there fails `LP-06`.
 */
public val NotesDb: Qualifier = named(name = "notes")

public fun notesTable(name: String): Qualifier = named(name = "notes-$name")

public val notesStorageModule: Module =
    module {
        single<NoteRepository>(qualifier = NotesDb) { SqlNoteRepository(database = get()) }
    }

public val notesModule: Module =
    module {
        includes(notesStorageModule, notesPresentationModule)
        factory { AddNote(repository = get()) }
    }
