# 5. CRUD API を作る

## ゴール

- リクエストとレスポンスの DTO、Service、Controller を作る
- curl で作成・取得・更新・削除ができる

## レイヤー構成

```mermaid
flowchart LR
  req[HTTP リクエスト] --> c[TodoController<br/>HTTP と DTO の変換]
  c --> s[TodoService<br/>業務ロジック・トランザクション]
  s --> r[TodoRepository<br/>DB アクセス]
  r --> db[(todos)]
```

## 手順

### 5-1. DTO

`TodoDtos.kt`

```kotlin
package com.example.todo.todo

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateTodoRequest(
    @field:NotBlank
    @field:Size(max = 100)
    val title: String,
)

data class UpdateTodoRequest(
    @field:NotBlank
    @field:Size(max = 100)
    val title: String,
    val completed: Boolean,
)

data class TodoResponse(
    val id: Long,
    val title: String,
    val completed: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun from(todo: Todo) = TodoResponse(
            id = requireNotNull(todo.id),
            title = todo.title,
            completed = todo.completed,
            createdAt = todo.createdAt,
            updatedAt = todo.updatedAt,
        )
    }
}
```

#### なぜエンティティをそのまま返さないのか

- API の形（外部との約束）と DB の形（内部の都合）を切り離せます。カラムを増やしても API は変わりません。
- 作成時に `id` や `createdAt` を送らせない、といった制御が型で表現できます。
- OpenAPI 定義も DTO から作られるので、DTO が「API の契約」そのものになります（8 章）。

#### `@field:` が必要な理由

Kotlin のコンストラクタ引数 `val title` は、「コンストラクタ引数」「フィールド」「getter」の 3 つにコンパイルされます。
Bean Validation はフィールドの注釈を見るので、`@field:` で付け先を明示しています。

### 5-2. Service

`TodoService.kt`

```kotlin
package com.example.todo.todo

import org.springframework.data.domain.Sort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

class TodoNotFoundException(val id: Long) : RuntimeException("Todo $id not found")

@Service
@Transactional
class TodoService(private val repository: TodoRepository) {

    @Transactional(readOnly = true)
    fun findAll(): List<Todo> = repository.findAll(Sort.by("id"))

    @Transactional(readOnly = true)
    fun findById(id: Long): Todo =
        repository.findByIdOrNull(id) ?: throw TodoNotFoundException(id)

    fun create(title: String): Todo = repository.save(Todo(title = title))

    fun update(id: Long, title: String, completed: Boolean): Todo {
        val todo = findById(id)
        todo.title = title
        todo.completed = completed
        todo.updatedAt = Instant.now()
        return todo // 管理状態のエンティティなのでコミット時に UPDATE される
    }

    fun delete(id: Long) {
        repository.delete(findById(id))
    }
}
```

ポイントは次のとおりです。

- **コンストラクタインジェクション**: `@Autowired` は不要です。コンストラクタが 1 つなら Spring が自動で注入します。
- **`findByIdOrNull`**: Spring Data が用意している Kotlin 拡張関数です。`Optional` ではなく `Todo?` を返すので、エルビス演算子 `?:` と組み合わせられます。
- **`update` で `save` を呼んでいない**: トランザクション内で取得したエンティティは JPA の管理下にあり、変更はコミット時に自動で UPDATE されます（ダーティチェッキング）。

### 5-3. Controller

`TodoController.kt`

```kotlin
package com.example.todo.todo

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
@RequestMapping("/api/todos")
class TodoController(private val service: TodoService) {

    @GetMapping
    fun list(): List<TodoResponse> = service.findAll().map(TodoResponse::from)

    @GetMapping("/{id}")
    fun get(@PathVariable id: Long): TodoResponse = TodoResponse.from(service.findById(id))

    @PostMapping
    fun create(@Valid @RequestBody request: CreateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.create(request.title)
        return ResponseEntity
            .created(URI.create("/api/todos/${todo.id}"))
            .body(TodoResponse.from(todo))
    }

    @PutMapping("/{id}")
    fun update(
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateTodoRequest,
    ): TodoResponse = TodoResponse.from(service.update(id, request.title, request.completed))

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: Long) {
        service.delete(id)
    }
}
```

- 作成時は `201 Created` と `Location` ヘッダを返すのが REST の慣習です。`ResponseEntity.created(...)` がこの両方を設定します。
- 削除時は返す中身がないので `204 No Content` にしています。
- `@Valid` を付けると、DTO の `@NotBlank` などのチェックが実行されます（エラー時の扱いは 6 章）。

### 5-4. 動かしてみる

```bash
mise run dev
```

別のターミナルで実行します。

```bash
# 作成
curl -si -X POST localhost:8080/api/todos \
  -H 'Content-Type: application/json' \
  -d '{"title":"牛乳を買う"}'
```

```text
HTTP/1.1 201
Location: /api/todos/1
Content-Type: application/json

{"id":1,"title":"牛乳を買う","completed":false,"createdAt":"2026-11-28T08:34:23.762680Z","updatedAt":"2026-11-28T08:34:23.762682Z"}
```

```bash
# 一覧
curl -s localhost:8080/api/todos

# 1 件取得
curl -s localhost:8080/api/todos/1

# 更新
curl -s -X PUT localhost:8080/api/todos/1 \
  -H 'Content-Type: application/json' \
  -d '{"title":"牛乳を買う","completed":true}'

# 削除（204 が返る）
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE localhost:8080/api/todos/1
```

日時が `"2026-11-28T08:34:23.762680Z"` のような ISO 8601 形式（UTC）で返ることも確認してください。

## チェックポイント

- [ ] 作成・一覧・取得・更新・削除がすべて curl で動く
- [ ] 作成時に 201 と `Location` ヘッダが返る
- [ ] 存在しない ID（`/api/todos/999`）を取得すると何が返るか確認した（500 になるはずです。次章で直します）

```bash
git add -A && git commit -m "feat: Todo の CRUD API を追加"
```

次へ: [6. バリデーションとエラーレスポンス](06-error-handling.md)
