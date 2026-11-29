# 7. Testcontainers でテストを書く

## ゴール

- 本物の PostgreSQL を使った API テストを書く
- `mise run test` で実行できるようにする

## Testcontainers とは

テストの実行中だけ Docker コンテナ（ここでは PostgreSQL）を起動し、終わったら捨ててくれるライブラリです。

- H2 などのインメモリ DB と違い、本番と同じ DB で検証できます。
- `docker compose` の DB とは別のコンテナを使うので、開発中のデータを壊しません。

2 章で生成された `TestcontainersConfiguration` をそのまま使います。

## 手順

### 7-1. API テストを書く

`src/test/kotlin/com/example/todo/todo/TodoControllerTest.kt`

```kotlin
package com.example.todo.todo

import com.example.todo.TestcontainersConfiguration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class TodoControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val repository: TodoRepository,
) {

    @BeforeEach
    fun setUp() {
        repository.deleteAll()
    }

    @Test
    fun `Todo を作成して取得できる`() {
        mockMvc.post("/api/todos") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": "牛乳を買う"}"""
        }.andExpect {
            status { isCreated() }
            header { exists("Location") }
            jsonPath("$.title") { value("牛乳を買う") }
            jsonPath("$.completed") { value(false) }
        }

        mockMvc.get("/api/todos").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
        }
    }

    @Test
    fun `Todo を更新して削除できる`() {
        val id = repository.save(Todo(title = "掃除")).id

        mockMvc.put("/api/todos/$id") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": "掃除する", "completed": true}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.completed") { value(true) }
        }

        mockMvc.delete("/api/todos/$id").andExpect { status { isNoContent() } }
        mockMvc.get("/api/todos/$id").andExpect { status { isNotFound() } }
    }

    @Test
    fun `title が空だと 400 を返す`() {
        mockMvc.post("/api/todos") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": ""}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Bad Request") }
        }
    }

    @Test
    fun `存在しない Todo は 404 を返す`() {
        mockMvc.get("/api/todos/9999").andExpect {
            status { isNotFound() }
            jsonPath("$.title") { value("Todo Not Found") }
        }
    }
}
```

ポイントは次のとおりです。

- **バッククォートのテスト名**: Kotlin では関数名をバッククォートで囲むと、日本語やスペースを使えます。テストレポートが読みやすくなります。
- **MockMvc の Kotlin DSL**: `mockMvc.post(...) { ... }.andExpect { ... }` という書き方は、Spring が Kotlin 向けに用意している DSL です。
- **`@AutoConfigureMockMvc` のパッケージ**: Spring Boot 4 で `org.springframework.boot.webmvc.test.autoconfigure` に移動しました。古い記事の import ではコンパイルできないので注意してください。
- **コンストラクタで `@Autowired`**: JUnit 5 では、テストクラスのコンストラクタ引数に `@Autowired` を付けて注入できます。`lateinit var` を使わずに済みます。

> 6-3 の演習をやった場合は、6-3 の最後にあるテスト（`バリデーションエラーでは errors にフィールドと理由が入る`）も、このクラスに足してください。

### 7-2. 実行する

```bash
./gradlew test
```

テストの結果は `build/reports/tests/test/index.html` をブラウザで開くと確認できます。

### 7-3. mise のタスクに追加する

`mise.toml` に追記します。

```toml
[tasks.test]
description = "テストを実行する"
run = "./gradlew test"
```

```bash
mise run test
```

## 補足: テスト用 DB でアプリを起動する

`src/test/kotlin/com/example/todo/TestTodoApplication.kt` は、Testcontainers の DB 付きでアプリを起動するための `main` です。

```bash
./gradlew bootTestRun
```

`compose.yaml` の DB を立てなくても、使い捨ての DB でアプリを触れます。

## チェックポイント

- [ ] `mise run test` が成功する（`TodoControllerTest` 4 件と `TodoApplicationTests` 1 件。6-3 のテストも足した場合は `TodoControllerTest` が 5 件）
- [ ] わざとコントローラーのステータスを変えて、テストが落ちることを確認した

```bash
git add -A && git commit -m "test: Todo API のテストを追加"
```

次へ: [8. OpenAPI 定義を出す（springdoc）](08-openapi.md)
