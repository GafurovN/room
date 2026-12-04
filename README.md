# Room Notes

Seminar 15 Android project. Open this directory in Android Studio and run **app**. It uses the Android Studio JDK, Android SDK 37, and supports Android 8.0 and later.

## Build and test

| Check | Windows command from this directory |
|---|---|
| Debug APK | `.\gradlew.bat :app:assembleDebug` |
| JVM ViewModel tests | `.\gradlew.bat test` |
| Device tests | `.\gradlew.bat :app:connectedDebugAndroidTest` |

On Linux and macOS, use `./gradlew`. Device tests need an emulator or USB-connected phone. See [NOTES.md](NOTES.md) for the exercises and observations.

## App

- **Notes** creates, pins, deletes, and expands notes. Search waits 300 ms after typing, and sorting is applied in the ViewModel.
- **Notebooks** groups notes. Deleting a notebook after confirmation deletes its notes and their tag links.
- **Tags** shows the associations in both directions.
- **GitHub** loads users from Room and refreshes via Retrofit. The refresh replaces cached rows only after a successful fetch, in one transaction.
- **Room lab** shows the main-thread restriction and the current local schema in debug builds.

Room emits database changes through Flow. The ViewModels expose UI models and Compose collects them with the screen lifecycle. The notebook, note and tag-link writes use database constraints or transactions where they need to be atomic.

## Database

```mermaid
erDiagram
    NOTEBOOK o|--o{ NOTE : contains
    NOTE ||--o{ NOTE_TAG : links
    TAG ||--o{ NOTE_TAG : labels
    NOTE ||--o| ARCHIVED_NOTE : legacy_flag
    NOTEBOOK {
        long id PK
        string name
    }
    NOTE {
        long id PK
        long notebookId FK
        string title
        string content
        long created_at
        boolean pinned
        string priority
        long reminderAt
    }
    NOTE_TAG {
        long noteId PK,FK
        long tagId PK,FK
    }
    TAG {
        long id PK
        string name UK
    }
    ARCHIVED_NOTE {
        long noteId PK,FK
    }
    CONTACT {
        long id PK
        string street
        string city
        string work_street
        string work_city
        string labels
    }
    GITHUB_USER {
        long id PK
        string login
    }
```

The compiler-generated [schema versions](app/schemas/uz.ttpu.roomnotes.data.AppDatabase/) are versioned with the code. Version 2 adds `priority` with a `NORMAL` default. Version 3 renames the storage column from `body` to `content` using an auto-migration. Version 4 rebuilds the notes table, preserving links, the ID sequence, and prior archived flags. The released database builder registers the required migrations.
