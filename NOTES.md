# Seminar 15 · Room notes

The lecture slides were unavailable. These answers use the handout’s question numbering and the Android and SQLite references cited below.

## 1–5 · Entities, DAOs and database

**Q1.** An entity defines a table, its columns and constraints. A DAO declares operations and maps query results. A Room database brings the entities and DAOs together and owns SQLite connection management and migrations. Room checks SQL against the declared schema, checks how rows map to Kotlin, generates the bind/read adapters, and supplies Flow invalidation. A misspelled column in `@Query` fails compilation before the app can run. [Room 2.x](https://developer.android.com/training/data-storage/room/v2)

**Q2.** The version catalog declares `room-runtime`, `room-ktx`, and `room-compiler`. Gradle runs the compiler through KSP and generates `NoteDao_Impl.kt` and `AppDatabase_Impl.kt` under `app/build/generated/ksp/debug/kotlin`. The generated insert delegates to Room’s bind adapter and returns SQLite’s row ID.

```kotlin
public override suspend fun insert(note: Note): Long = performSuspending(__db, false, true) { _connection ->
  val _result: Long = __insertAdapterOfNote.insertAndReturnId(_connection, note)
  _result
}
```

KSP reads Kotlin symbols directly, including Kotlin types and nullability. KAPT first produces Java stubs to feed Java annotation processors, which adds work and can hide Kotlin-specific information from processors. [KSP](https://github.com/google/ksp)

**Q3.** The note has an auto-generated ID, a `created_at` column and index, and an in-memory `isSelected` property marked `@Ignore`. `persistsColumnsAndConverters` checks the actual SQLite metadata. The final schema stores the Kotlin `body` property in `content` after the version 3 rename. I added three notes on API 37 and captured the schema from the app’s Room lab screen, which reads SQLite metadata using `PRAGMA`.

![Room lab shows three notes, their columns, indexes, and the prefixed work address columns](evidence/room-schema.png)

**Q4.** `insert` returns the generated ID, `insertAll` returns one ID per input, and `@Update` and `@Delete` return the number of affected rows. Updating a missing ID returns 0. Default `@Insert` uses the abort conflict strategy and a duplicate primary key triggers `android.database.sqlite.SQLiteConstraintException` with the Android SQLite backend. The API 37 test logged `insert=1, insertAll=[2, 3]`, `update=1, missing update=0`, and `delete=1`.

**Q5.** Three isolated KSP builds produced these errors. The clean project built again after the experiments.

1. An unknown column in `@Query`.

   ```text
   There is a problem with the query: [SQLITE_ERROR] SQL error or missing database (no such column: unknown_column)
   Not sure how to convert the query result to this function's return type (kotlin.collections.List<kotlin.String>).
   ```

   `no such column` identifies the typo to fix first. The mapping error followed because the SQL could not be validated.

2. A DAO query returning `Thread`.

   ```text
   Not sure how to convert the query result to this function's return type (java.lang.Thread).
   ```

   The named return type points to the DAO signature. Return a supported scalar, entity, or data class whose fields match the selected columns.

3. An entity field of type `Thread`.

   ```text
   Cannot figure out how to save this property into database. You can consider adding a type converter for it.
   ```

   The error points to the entity field. Exclude a runtime-only object with `@Ignore` or persist a separate supported value that represents it.

## 6–10 · Queries, threads and conversion

**Q6.** The DAO queries by date, ID, and title substring, and returns a count. On the API 37 emulator, `SALOM` matched `Salom`, and `САЛОМ` matched both `Салом` and `Ассалом`. Upstream SQLite’s default `LIKE` folds ASCII case. Android’s platform SQLite can include ICU, so the device test checks the behavior of the installed SQLite engine. For consistent multilingual behavior across backends, normalize and case-fold a search column and the input using the same Unicode rules. [SQLite LIKE](https://www.sqlite.org/lang_expr.html#like) · [Android SQLite build](https://android.googlesource.com/platform/external/sqlite/+/b5ce22413644e48bdf0595f22f323e11466be759/dist/Android.bp)

**Q7.**

| DAO return | Execution | Call from main? |
|---|---|---|
| `suspend List<Note>` | Room switches to its query dispatcher | Yes |
| `Flow<List<Note>>` | Room runs the read off the main thread as the stream is collected | Yes |
| A plain `List<Note>` | The calling thread | No. Room throws `IllegalStateException` on main. |
| `LiveData<Int>` | Room schedules the query off the main thread when observed | Yes |

Flow and LiveData describe observable values, so creating the stream does not wait on SQL and needs no `suspend` modifier. Room uses its invalidation tracker to rerun observers of changed tables after a committed write. [Room asynchronous queries](https://developer.android.com/training/data-storage/room/async-queries)

**Q8.** The debug **Room lab** buttons exercise a blocking main-thread call, a separate in-memory database with main-thread queries allowed, and a suspend read launched in `viewModelScope`. The isolated override returns an empty list, and the suspend call reads the live database. The blocking call produced this error on API 37.

```text
java.lang.IllegalStateException: Cannot access database on the main thread since it may potentially lock the UI for a long period of time.
```

The override is useful in a controlled test. Keeping real app queries off the main thread prevents blocked frames and ANRs.

**Q9.** `Instant` is stored as nullable epoch milliseconds, tag-label lists as JSON, and priority as an enum name. The device test round-trips null and non-null instants, an empty list, commas and quotes. Enum names survive a reorder. Renaming a stored name still requires compatibility handling.

**Q10.** A contact stores `street` and `city` at home and `work_street` and `work_city` at work. Without the prefix, the isolated KSP build failed with these messages.

```text
Multiple properties have the same columnName: street. Property names: home > street, work > street.
Multiple properties have the same columnName: city. Property names: home > city, work > city.
[SQLITE_ERROR] SQL error or missing database (duplicate column name: street)
```

The `work_` prefix makes those columns distinct. Embed values that have the same lifecycle as the owner. Use a separate table for shared, independently addressed or one-to-many data.

## 11–15 · ViewModel, Flow and Compose

**Q11.** The factory builds the repository from the singleton database. The device recreation test compares a manually constructed instance against the instance owned by the Activity’s `ViewModelStore`. One API 37 run logged `manual 88759485 → 1655474, factory 77097192 → 77097192`. The managed instance also retained the draft.

**Q12.** Blank titles are rejected, surrounding whitespace is trimmed, and titles longer than 100 characters after trimming are rejected. JVM tests exercise these rules with a repository fake backed by `MutableStateFlow`.

**Q13.** `viewModelScope` owns and cancels the sharing coroutine. `WhileSubscribed(5_000)` keeps upstream active for five seconds after the last collector disappears, bridging a quick rotation. A longer trip to the background stops upstream collection while retaining the current state. The initial `emptyList()` fills the state before the first database result. `Eagerly` starts collecting immediately and continues until the scope ends. `collectAsStateWithLifecycle` collects while the screen is started, while `collectAsState` follows the composable’s presence in composition. [StateFlow and SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)

**Q14.** The search state waits 300 ms, drops identical terms, and cancels the old Room flow using `flatMapLatest`. Debug builds log SQL and bound arguments under `RoomSql`. On API 37, the control executed one search per input. The debounced run executed only the final search.

```text
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [S]
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [Sa]
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [Sal]
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [Salo]
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [Salom]
Search SQL: SELECT * FROM note WHERE title LIKE '%' || ? || '%' ORDER BY created_at DESC, id DESC | [Salom]
Query counts: without=5, with=1
```

**Q15.** The ViewModel combines the matching-note flow with the current sort and notebook. It maps entities into `NoteUi` and uses a stable date/ID tie-break. A five-note JVM test includes two identical titles and checks newest, title and pinned-first ordering.

## 16–20 · Relations and constraints

**Q16.** `NotebookWithNotes` embeds the notebook and relates notes through `notebookId`. A Room relation can execute more than one SELECT. A read transaction gives the parent and child queries the same database snapshot.

**Q17.** `CASCADE` deletes dependent child rows, `RESTRICT` rejects the parent delete as soon as a child reference is found, `SET_NULL` clears a nullable child key, and `NO_ACTION` leaves constraint checking to the applicable statement or transaction boundary. Room enables SQLite foreign-key enforcement for databases with declared foreign keys. The child index avoids scanning the entire child table during parent updates or deletes. [SQLite foreign keys](https://www.sqlite.org/foreignkeys.html)

**Q18.** The instrumented tests check a cascade, a missing parent and a restricted delete. Both operations that violate the constraint are asserted to throw `SQLiteConstraintException`.

**Q19.** Inserting a conflicting notebook with `REPLACE` deletes the previous parent row and inserts its replacement. The delete cascades to all three notes. `@Upsert` updates the existing parent, so the three notes remain.

**Q20.** The junction table stores a unique `(noteId, tagId)` pair. Its composite key covers note-to-tag lookups. A separate `tagId` index covers the reverse direction. The tag screen displays both mappings, and the test links two notes to three tags.

## 21–25 · Indexes and migrations

**Q21.** A test inserts 50,000 notes and queries the last 50 with and without the date index. It verifies `SCAN note` before creating the index and `SEARCH note USING INDEX index_note_created_at` afterwards. The final API 37 run measured a median of 1.5988 ms for `SCAN note` and 0.1201 ms for `SEARCH note USING INDEX index_note_created_at (created_at>?)`, over five reads per plan.

**Q22.** Room uses the SQLite version to select a migration path. At startup it checks the identity hash against its generated model. Changing the schema without the corresponding version and migration can fail that check. Exported JSON snapshots hold the SQL, columns, constraints, indexes, and identity hashes used by migration generation and tests. Write a manual migration for complex work or an auto-migration for supported changes. The lab demonstrates destructive fallback only in an isolated test because it drops existing records. [Migrate Room databases](https://developer.android.com/training/data-storage/room/migrating-db-versions)

**Q23.** From version 1 to version 2, the version and identity hash change. The notes `CREATE TABLE` adds `priority TEXT NOT NULL DEFAULT 'NORMAL'`, the field list adds a non-null TEXT column with that default, and `setupQueries` updates the Room identity hash. Other entity definitions, indexes and foreign keys stay the same.

**Q24.** The manual 1→2 migration adds the priority column and fills existing rows with `NORMAL`. `MigrationTestHelper` validates two preserved rows and rejects a deliberately malformed migration that creates an INTEGER column with default `0`. The failure begins `Migration didn't properly handle:  note`. Room’s table diff reports `priority` as expected TEXT with default `'NORMAL'` and found INTEGER with default `0`.

**Q25.** Room’s 2→3 auto-migration maps `body` to `content`. The 3→4 rebuild moves archived flags to `archived_note`, preserving values while removing the old column. It also saves the junction links and the note ID sequence. Tests verify individual steps and a full upgrade. Opening version 2 without the complete path produced `A migration from 2 to 4 was required but not found.` Test-only destructive fallback recreates the schema and leaves the old rows unavailable.

## 26–30 · Test suites and capstone

**Q26.** The Android suite opens and closes a fresh in-memory Room instance per test. It covers inserts, updates, both deletion signatures, ordering, search, upsert and additional constraints.

**Q27.** Turbine checks empty, insert and update emissions. Writing to `contact` does not invalidate a query that depends on `note`. A global custom invalidation signal might re-run all observers even for an unrelated write. A Room query observes its own table dependencies.

**Q28.** JVM tests set the main dispatcher to `StandardTestDispatcher` and collect the ViewModel with a repository fake. They cover load, add, delete, validation, ordering and debounce without an Android device.

**Q29.** Retrofit fetches users before Room replaces the current cache in a transaction. MockWebServer tests cover a successful response, reopening the persisted cache with the server down, and the cache remaining intact after HTTP 404.

**Q30.** The debug APK built successfully. All 6 JVM tests and 26 Android instrumented tests passed, with the device suite run on the API 37 emulator. See the [app overview, ER diagram and build commands](README.md).
