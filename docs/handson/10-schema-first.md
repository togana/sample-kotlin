# 10. スキーマファーストに切り替える（kotlin-spring）

## ゴール

- `openapi/openapi.yaml` を **正**（手で直すもの）にする
- openapi-generator の kotlin-spring ジェネレーターで、コントローラーのインターフェースと DTO を生成する
- `TodoController` を、生成されたインターフェースの実装にする
- 定義とコードがずれたら、**コンパイルエラーで気づける** 状態にする

9 章の最後で比べたとおり、他システムとの連携が目的なら、定義を先に決めるスキーマファーストが向いています。
8 章でやった「注釈で補う」作業の多くが不要になることも、この章で確かめます。

## 何が変わるか

```mermaid
flowchart LR
  subgraph before[8〜9 章：コードファースト]
    direction LR
    c1[Kotlin のコード<br/>+ 注釈] -->|springdoc| y1[openapi.yaml<br/>（書き出したもの）]
  end
  subgraph after[10 章：スキーマファースト]
    direction LR
    y2[openapi.yaml<br/>（手で書く・正）] -->|kotlin-spring| g2[インターフェースと DTO<br/>（build/ に生成）]
    g2 -->|implements| c2[TodoController]
  end
```

| ファイル | 変更 |
| --- | --- |
| `openapi/openapi.yaml` | 書き出したものから、**手で直す正の定義** に変わる |
| `TodoDtos.kt` | **削除**。DTO は生成される |
| `OpenApiConfig.kt` | **削除**。springdoc を使わなくなる |
| `TodoController.kt` | 生成されたインターフェース `TodosApi` を実装する。`@Operation` や `@NotFoundResponse` などの注釈は **すべて不要** |
| `ApiExceptionHandler.kt` | 手書きの `FieldErrorDetail` と `ValidationProblemDetail` を削除し、生成された `FieldErrorDetail` を使う |
| `build.gradle.kts` / `libs.versions.toml` | openapi-generator の Gradle プラグインを追加。springdoc を外して、Swagger UI だけを使う |
| `src/main/resources/static/swagger-ui.html` | **追加**。手で書いた定義を Swagger UI で表示する |
| `mise.toml` | `openapi:export` タスクを削除（定義はもう書き出さない） |

API の振る舞い（URL、リクエスト、レスポンス、エラー）は、**1 点を除いて変わりません**（10-7 で説明します）。7 章のテストも、そのまま通ります。

## 手順

### 10-1. openapi.yaml を「正」として整える

9-1 で書き出した `openapi/openapi.yaml` を、これからは手で直していきます。最初に 3 か所を直します。

**1. サーバーの説明を直す**

```yaml
servers:
- url: http://localhost:8080
  description: ローカル開発        # 「Generated server url」から変更
```

**2. 各操作のレスポンスを、成功（2xx）を先に並べる**

書き出した定義では、`"404"` や `"400"` が `"200"` より先に書かれています。順番を入れ替えて、成功のレスポンスを先にします。たとえば `GET /api/todos/{id}` はこうなります。

```yaml
      responses:
        "200":
          description: OK
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/TodoResponse"
        "404":
          description: Todo が存在しない
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ProblemDetail"
```

PUT（200 → 400 → 404）、DELETE（204 → 404）、POST（201 → 400）も同じように並べ替えます。

> **なぜ順番が大事なのか**
> kotlin-spring は、レスポンスに書かれた Content-Type を、この順番のまま `produces = [...]` に並べます。
> `"404"` が先だと `produces = ["application/problem+json", "application/json"]` になり、成功したときのレスポンスまで `application/problem+json` として返されるおそれがあります。成功を先に書くと `["application/json", "application/problem+json"]` になります。
> 読む人にとっても、成功を先に書いたほうがわかりやすい、という理由もあります。

**3. `title` に「空白だけは不可」を書く**

`CreateTodoRequest` と `UpdateTodoRequest` の `title` を、次のように変えます（2 か所とも）。

```yaml
        title:
          type: string
          description: タイトル。空白だけの文字列は不可
          maxLength: 100
          x-field-extra-annotation: "@get:jakarta.validation.constraints.NotBlank"
```

5 章の DTO には `@NotBlank` が付いていましたが、OpenAPI には「空白だけは不可」を表す標準の書き方がありません。そのため、書き出した定義には `maxLength: 100`（`@Size` から）しか残っていませんでした。このまま生成すると `@NotBlank` が付かず、`{"title":"   "}` が通ってしまいます。

- **`x-field-extra-annotation`**：kotlin-spring が読む独自の拡張（`x-` で始まる項目は、OpenAPI では自由に足してよい）です。ここに書いた注釈が、生成される DTO のプロパティにそのまま付きます。
- **`description`**：`x-field-extra-annotation` は Kotlin / Java 向けの指定で、TypeScript など他の言語のクライアントには伝わりません。連携先の人が読めるように、説明文にも書いておきます。
- `minLength: 0` は意味がないので消しています。

### 10-2. Gradle プラグインで、インターフェースと DTO を生成する

`gradle/libs.versions.toml` に追加します。

```toml
[versions]
# ...既存の行の下に追加
openapi-generator = "7.28.0"

[plugins]
# ...既存の行の下に追加
openapi-generator = { id = "org.openapi.generator", version.ref = "openapi-generator" }
```

9 章で Docker から使ったものと同じバージョン（7.28.0）にしておきます。

`build.gradle.kts` の `plugins` に追加します。

```kotlin
plugins {
	// ...既存の行
	alias(libs.plugins.openapi.generator)
}
```

`build.gradle.kts` の最後に、生成の設定を足します。

```kotlin
openApiGenerate {
	generatorName = "kotlin-spring"
	inputSpec = layout.projectDirectory.file("openapi/openapi.yaml")
	outputDir = layout.buildDirectory.dir("generated/openapi")
	apiPackage = "com.example.todo.api"
	modelPackage = "com.example.todo.api.model"
	// インターフェースと DTO だけを生成する（build.gradle.kts や例外ハンドラなどは作らない）
	globalProperties = mapOf("apis" to "", "models" to "")
	configOptions = mapOf(
		"useSpringBoot4" to "true",
		"interfaceOnly" to "true",
		"useTags" to "true",
		"skipDefaultInterface" to "true",
		"documentationProvider" to "none",
		"annotationLibrary" to "none",
		// 7.24.0 で増えたオプション。指定しないと警告が出るので、以前と同じ生成結果（false）を明示する
		"generateJsonIncludeAnnotations" to "false",
		"generateJsonSetterNullsAnnotations" to "false",
	)
	// ProblemDetail は生成せず、Spring の ProblemDetail を使う
	schemaMappings = mapOf("ProblemDetail" to "org.springframework.http.ProblemDetail")
	// date-time を、エンティティと同じ Instant にする
	typeMappings = mapOf("DateTime" to "java.time.Instant")
}

tasks.compileKotlin {
	dependsOn(tasks.openApiGenerate)
}
```

既存の `kotlin { ... }` ブロックの中にも 1 つ足します。

```kotlin
kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
	}
	// 生成されたコードも、コンパイルの対象にする
	sourceSets.main {
		kotlin.srcDir(layout.buildDirectory.dir("generated/openapi/src/main/kotlin"))
	}
}
```

| 設定 | 意味 |
| --- | --- |
| `inputSpec` / `outputDir` | 入力の定義と、生成先。生成先は `build/` の下なので、生成されたコードは **コミットしない** |
| `apiPackage` / `modelPackage` | 生成されるインターフェースと DTO のパッケージ。手で書くコード（`com.example.todo.todo`）とは分ける |
| `globalProperties = mapOf("apis" to "", "models" to "")` | インターフェースと DTO だけを生成する。これを書かないと、`build.gradle.kts`、`pom.xml`、独自の `@ControllerAdvice`（6 章の `ApiExceptionHandler` とぶつかる）まで生成される |
| `useSpringBoot4` | Spring Boot 4 向けのコードにする（`jakarta.*` を使うなど） |
| `interfaceOnly` | インターフェースだけを生成し、実装（コントローラー）は自分で書く |
| `useTags` | `tags: [todos]` からインターフェース名を決める（`TodosApi`） |
| `skipDefaultInterface` | インターフェースのメソッドに、仮の実装（501 を返すもの）を付けない。実装し忘れるとコンパイルエラーになる |
| `documentationProvider` / `annotationLibrary` | springdoc や Swagger の注釈を付けない（定義はもう YAML が正なので不要） |
| `generateJsonIncludeAnnotations` / `generateJsonSetterNullsAnnotations` | DTO に `@JsonInclude` や `@JsonSetter(nulls = ...)` を付けるかどうか。7.24.0 で増えたオプションで、指定しないと「is not set」という警告が生成のたびに出る。`false` は以前と同じ生成結果（付けない）で、JSON の扱いは Spring Boot の Jackson の設定に任せる |
| `schemaMappings` | 定義の `ProblemDetail` を、生成せずに Spring の `org.springframework.http.ProblemDetail` として扱う。生成させると、`HashMap` を継承した使い道のないクラスができる |
| `typeMappings` | `format: date-time` は既定では `OffsetDateTime` になる。エンティティに合わせて `Instant` にする |
| `tasks.compileKotlin { dependsOn(...) }` | コンパイルの前に、必ず生成する |

> プラグイン 7.28.0 では、`inputSpec` と `outputDir` はファイルとディレクトリの型です。`"$projectDir/openapi/openapi.yaml"` のような文字列を渡すと、`Argument type mismatch` のエラーになります。

生成してみます。

```bash
./gradlew openApiGenerate
```

次のようなメッセージが出ますが、どちらもお知らせなので対応は不要です。

| メッセージ | 意味 |
| --- | --- |
| `OpenAPI 3.1 support is still in beta` | openapi-generator の OpenAPI 3.1 対応はベータ版、というお知らせ。この定義では問題なく生成できる |
| `Worker isolation: classloader ...` | ジェネレーターを Gradle の中でどう動かすかの案内。メモリが足りなくなったときの設定が書かれている |

`generateJsonIncludeAnnotations` などの 2 つを書いていないと、`'generateJsonIncludeAnnotations' is not set. Defaulting to false ...` という警告も出ます。上の設定で明示しておけば出ません（明示しても、しなくても、生成されるコードは同じです）。

> **`Deprecated Gradle features were used in this build, making it incompatible with Gradle 10.`**
> このプラグインを入れると、ビルドの最後にこの警告が出るようになります。詳しく見るには、次のように実行します。
>
> ```bash
> ./gradlew help --warning-mode all -Dorg.gradle.deprecation.trace=true
> ```
>
> ```text
> The Configuration.setVisible(boolean) method has been deprecated. This is scheduled to be removed in Gradle 11.
> ...
> 	at org.openapitools.generator.gradle.plugin.OpenApiGeneratorPlugin.apply(OpenApiGeneratorPlugin.kt:69)
> ```
>
> - **出どころ**：openapi-generator の Gradle プラグイン（7.28.0）が、自分用の設定（`generatorExtraClasspath`）を作るときに `setVisible(false)` を呼んでいます。このプラグインを入れる前（9 章まで）は、非推奨の警告は 0 件でした。
> - **影響**：[Gradle 9 のアップグレードガイド](https://docs.gradle.org/9.9.2/userguide/upgrading_version_9.html#deprecate-visible-property) によると、`Configuration.visible` は Gradle 9.0.0 から **何の効果もなく**、Gradle 11.0.0 で削除されます。今のビルドや生成の結果には影響しません。
> - **対応**：自分の `build.gradle.kts` では使っていないので、直すものはありません。Gradle Wrapper を 11 に上げるときに、プラグインがこの呼び出しを直したバージョンを出しているか、リリースノートを確かめてください（2026-11 時点では 7.28.0 が最新）。
>
> `org.gradle.warning.mode=none` で警告をすべて止めることもできますが、ほかの大事な警告まで見えなくなるので、おすすめしません。

`build/generated/openapi/src/main/kotlin/` に、次の 6 ファイルができます。

```text
com/example/todo/api/TodosApi.kt                         # インターフェース
com/example/todo/api/model/CreateTodoRequest.kt          # DTO
com/example/todo/api/model/UpdateTodoRequest.kt
com/example/todo/api/model/TodoResponse.kt
com/example/todo/api/model/FieldErrorDetail.kt
com/example/todo/api/model/ValidationProblemDetail.kt
```

`TodosApi.kt` を開くと、`operationId` がメソッド名に、パスやメソッドが `@RequestMapping` に、`requestBody` が `@Valid @RequestBody` の引数になっています。

```kotlin
@RestController
@Validated
interface TodosApi {

    @RequestMapping(
        method = [RequestMethod.POST],
        // "/api/todos"
        value = [PATH_CREATE_TODO],
        produces = ["application/json", "application/problem+json"],
        consumes = ["application/json"]
    )
    fun createTodo(
        @Valid @RequestBody createTodoRequest: CreateTodoRequest
    ): ResponseEntity<TodoResponse>

    // getTodo / listTodos / updateTodo / deleteTodo も同じ形
}
```

`CreateTodoRequest.kt` には、YAML の `maxLength` と `x-field-extra-annotation` から、注釈が付いています。

```kotlin
data class CreateTodoRequest(
    @get:Size(max=100)
    @get:jakarta.validation.constraints.NotBlank
    @param:JsonProperty("title", required = true)
    @get:JsonProperty("title", required = true) val title: kotlin.String
)
```

> **エディタで赤くなるとき（`Unresolved reference 'api'` など）**
> 生成されたコードは `build/` の下にあり、10-2 で `build.gradle.kts` に「生成先もソースに含める」設定を足しました。エディタがこの変更をまだ読み込んでいないと、`com.example.todo.api` が見つからず、そこから芋づる式に `TodosApi` や `CreateTodoRequest` などのエラーがたくさん出ます。
> ターミナルの `./gradlew` は毎回 `build.gradle.kts` を読むので、エディタが赤くてもビルドやテストは正しく動きます。
>
> 1. `./gradlew openApiGenerate`（または `./gradlew build`）を一度実行して、コードを生成しておく
> 2. エディタで、Gradle プロジェクトを読み込み直す
>    - **VS Code（Kotlin by JetBrains）**：コマンドパレット（⌘ + Shift + P）で **「Reload Workspace」** を実行する。直らなければ「Restart Language Server」、それでもだめなら「Clear Caches and Restart Language Server」
>    - **IntelliJ IDEA**：Gradle ツールウィンドウの「Reload All Gradle Projects」（象のアイコン）を押す
>
> `build.gradle.kts` でソースの場所や依存を変えたときは、いつもこの読み込み直しが必要です。

### 10-3. 手書きの DTO を、生成された DTO に置き換える

**`TodoDtos.kt` を削除します。** `CreateTodoRequest`、`UpdateTodoRequest`、`TodoResponse` は、すべて生成されたもの（`com.example.todo.api.model`）を使います。

```bash
git rm src/main/kotlin/com/example/todo/todo/TodoDtos.kt
```

**`ApiExceptionHandler.kt` から、手書きの `FieldErrorDetail` と `ValidationProblemDetail` を削除します。** どちらも定義から生成されるようになりました。`errors` には、生成された `FieldErrorDetail` を使います。

```kotlin
package com.example.todo.todo

import com.example.todo.api.model.FieldErrorDetail
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(TodoNotFoundException::class)
    fun handleNotFound(e: TodoNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Todo ${e.id} が見つかりません").apply {
            title = "Todo Not Found"
        }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = ex.body.apply {
            detail = "入力内容に誤りがあります"
            setProperty(
                "errors",
                ex.bindingResult.fieldErrors.map {
                    FieldErrorDetail(field = it.field, message = it.defaultMessage ?: "不正な値です")
                },
            )
        }
        return handleExceptionInternal(ex, problem, headers, status, request)
    }
}
```

変わったのは import の 1 行（`com.example.todo.api.model.FieldErrorDetail`）と、ファイルの先頭にあった 2 つのクラスがなくなったことだけです。
エラーレスポンスの `errors` の形も、定義から生成されたクラスで作るので、**定義とずれなくなります**。

### 10-4. TodoController を、生成されたインターフェースの実装にする

`TodoController.kt` を次のように書き換えます。

```kotlin
package com.example.todo.todo

import com.example.todo.api.TodosApi
import com.example.todo.api.model.CreateTodoRequest
import com.example.todo.api.model.TodoResponse
import com.example.todo.api.model.UpdateTodoRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
class TodoController(private val service: TodoService) : TodosApi {

    override fun listTodos(): ResponseEntity<List<TodoResponse>> =
        ResponseEntity.ok(service.findAll().map { it.toResponse() })

    override fun getTodo(id: Long): ResponseEntity<TodoResponse> =
        ResponseEntity.ok(service.findById(id).toResponse())

    override fun createTodo(createTodoRequest: CreateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.create(createTodoRequest.title)
        return ResponseEntity
            .created(URI.create("/api/todos/${todo.id}"))
            .body(todo.toResponse())
    }

    override fun updateTodo(id: Long, updateTodoRequest: UpdateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.update(id, updateTodoRequest.title, updateTodoRequest.completed)
        return ResponseEntity.ok(todo.toResponse())
    }

    override fun deleteTodo(id: Long): ResponseEntity<Unit> {
        service.delete(id)
        return ResponseEntity.noContent().build()
    }
}

/** エンティティを、生成された DTO（API の形）に変換する */
private fun Todo.toResponse() = TodoResponse(
    id = requireNotNull(id),
    title = title,
    completed = completed,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
```

8 章の版と比べると、次のものがすべてなくなっています。

- `@RequestMapping("/api/todos")`、`@GetMapping`、`@PostMapping` などのマッピング
- `@Valid @RequestBody` や `@PathVariable`
- `@Tag`、`@Operation`、`@ResponseStatus`
- `@NotFoundResponse`、`@BadRequestResponse` とその定義

これらは生成された `TodosApi` に書かれていて、Spring はインターフェースに付いた注釈も読みます。コントローラーに残るのは、**中身の処理だけ** です。

- **`: TodosApi`** と **`override`**：インターフェースのメソッドを実装しています。メソッド名と引数・戻り値の型は、定義で決まります。
- **`@RestController`** だけは、クラスにも付けます。インターフェースに付いた `@RestController` では、Spring がクラスを見つけてくれない（コンポーネントスキャンの対象にならない）ためです。
- **`ResponseEntity`**：生成されたインターフェースの戻り値が `ResponseEntity<...>` なので、成功時のステータスはここで決めます（`ok` で 200、`created` で 201、`noContent` で 204）。
- **`Todo.toResponse()`**：5 章の `TodoResponse.from(todo)` の代わりです。生成された DTO にはメソッドを足せない（足しても次の生成で消える）ので、拡張関数にしています。

ここまでで、コンパイルとテストが通ることを確かめます。

```bash
./gradlew test
```

### 10-5. springdoc をやめて、手で書いた定義を Swagger UI で表示する

定義はもう `openapi.yaml` が正なので、springdoc にコードから定義を作らせる必要はありません。Swagger UI の画面だけを残します。

> **springdoc のままでは、うまくいかなかった**
> springdoc には、Swagger UI で表示する定義を切り替える `springdoc.swagger-ui.url` という設定があります。ただし springdoc 3.2.1 では、コードからの定義の生成（`springdoc.api-docs.enabled`）を止めると、Swagger UI も一緒に止まりました（`swagger-ui.enabled: true` を明示しても 404）。
> 生成を止めずに残すと、`/v3/api-docs` に「生成されたインターフェースから作った、正ではない定義」がもう 1 つ出てきてしまいます。
> そこで、springdoc を外して、Swagger UI の画面のファイル（WebJar）だけを使います。

**1. `OpenApiConfig.kt` を削除します。** 8-4 の API 情報も 8-6 のカスタマイザーも、もう不要です（API 情報は `openapi.yaml` の `info` に書かれています）。

```bash
git rm src/main/kotlin/com/example/todo/OpenApiConfig.kt
```

**2. springdoc を外して、Swagger UI の WebJar を入れます。** `gradle/libs.versions.toml` を次のように変えます。

```toml
[versions]
# springdoc = "3.2.1" を消して、代わりに追加
swagger-ui = "5.36.0"

[libraries]
# springdoc-openapi-starter-webmvc-ui の行を消して、代わりに追加
swagger-ui = { module = "org.webjars:swagger-ui", version.ref = "swagger-ui" }
webjars-locator-lite = { module = "org.webjars:webjars-locator-lite" }
```

`build.gradle.kts` の `dependencies` から `implementation(libs.springdoc.openapi.starter.webmvc.ui)` を消し、次の 2 行を足します。

```kotlin
	runtimeOnly(libs.swagger.ui)
	runtimeOnly(libs.webjars.locator.lite)
```

- **`swagger-ui`**：Swagger UI の画面（JavaScript と CSS）を jar にしたもの（WebJar）です。Spring Boot が `/webjars/swagger-ui/...` で配ってくれます。
- **`webjars-locator-lite`**：`/webjars/swagger-ui/5.36.0/...` のようにバージョンを URL に書かなくても配れるようにするライブラリです。バージョンは Spring Boot が管理しています。
- どちらもコードからは使わないので、`runtimeOnly` にしています。

**3. ロックファイルを更新します。**

依存を **減らした** ときも、ロックファイルを更新するまではビルドが止まります。たとえば次のようなエラーが出ます（どのライブラリが表示されるかは、実行のたびに変わります）。

```text
> Did not resolve 'io.swagger.core.v3:swagger-models:3.0.0' which is part of the dependency lock state
> Did not resolve 'org.webjars:swagger-ui:5.35.1' which is part of the dependency lock state
```

```bash
./gradlew dependencies --write-locks
git diff gradle.lockfile
```

差分を見ると、springdoc と、8-1 で一緒に入ってきた `swagger-core`、`swagger-models`、`swagger-annotations`、`snakeyaml-engine` などが、まとめて消えています。

**4. `openapi.yaml` を jar に含めます。** `build.gradle.kts` に追加します。

```kotlin
// Swagger UI で表示するために、openapi.yaml を static/ にコピーして jar に含める
tasks.processResources {
	from("openapi/openapi.yaml") {
		into("static")
	}
}
```

`src/main/resources/static/` に置いたファイルは、Spring Boot がそのまま配ります。これで `http://localhost:8080/openapi.yaml` で定義が取れるようになります。

**5. Swagger UI の画面を作ります。** `src/main/resources/static/swagger-ui.html` を作ります。

```html
<!doctype html>
<html lang="ja">
<head>
  <meta charset="utf-8">
  <title>Todo API - Swagger UI</title>
  <link rel="stylesheet" href="/webjars/swagger-ui/swagger-ui.css">
</head>
<body>
  <div id="swagger-ui"></div>
  <script src="/webjars/swagger-ui/swagger-ui-bundle.js"></script>
  <script>
    // 手で書いた定義（openapi/openapi.yaml をビルド時にコピーしたもの）を表示する
    SwaggerUIBundle({ url: "/openapi.yaml", dom_id: "#swagger-ui" });
  </script>
</body>
</html>
```

8 章と同じ http://localhost:8080/swagger-ui.html で開けます。

**6. `application.yaml` から `springdoc:` の設定を消します。**

```yaml
springdoc:
  default-produces-media-type: application/json
```

この 2 行は、もう読む人がいないので削除します。

### 10-6. mise.toml から openapi:export を消す

9-1 の `openapi:export` タスクは、「起動中のアプリから定義を書き出して `openapi/openapi.yaml` を上書きする」ものです。
スキーマファーストでは定義を手で書くので、このタスクは **実行すると正の定義を壊してしまいます**（そもそも `/v3/api-docs` はもうないので失敗します）。`mise.toml` から削除してください。

`openapi:client`（TypeScript クライアントの生成）は、同じ `openapi/openapi.yaml` を読むので、そのまま使えます。

### 10-7. 確かめる

まず、きれいな状態からビルドします。

```bash
./gradlew clean build
```

`> Task :openApiGenerate` → `> Task :compileKotlin` の順に実行され、テストも 6 件すべて通れば OK です。

アプリを起動して、API が 9 章までと同じように動くことを確かめます。

```bash
mise run dev
```

```bash
curl -si -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{"title":"牛乳を買う"}'
# => HTTP/1.1 201、Location: /api/todos/...、Content-Type: application/json

curl -si -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{"title":"   "}'
# => HTTP/1.1 400、Content-Type: application/problem+json
#    {"detail":"入力内容に誤りがあります","status":400,"title":"Bad Request","errors":[{"field":"title","message":"空白は許可されていません"}]}

curl -si localhost:8080/api/todos/999
# => HTTP/1.1 404、Content-Type: application/problem+json
```

| 確認すること | 期待する結果 |
| --- | --- |
| 作成・取得・更新・削除 | 201 / 200 / 200 / 204。成功時の Content-Type は `application/json` |
| `{"title":"   "}` | 400 と `errors`（10-1 の `@NotBlank` が効いている） |
| http://localhost:8080/swagger-ui.html | 手で書いた定義が表示され、サーバーの説明が「ローカル開発」になっている |
| http://localhost:8080/v3/api-docs | **404**（アプリはもう定義を作らない） |
| `mise run openapi:client` で生成し直した `TodosApi.ts` | 9 章のときと **同じ**（連携先から見ると、API は何も変わっていない） |

#### 1 つだけ変わる点：DELETE に `Accept: application/json` を付けると 406 になる

```bash
curl -si -X DELETE -H 'Accept: application/json' localhost:8080/api/todos/1
```

```text
HTTP/1.1 406
Content-Type: application/problem+json

{"detail":"Acceptable representations: [application/problem+json].","status":406,"title":"Not Acceptable"}
```

| | 移行前（コードファースト） | 移行後（スキーマファースト） |
| --- | --- | --- |
| `DELETE`（`Accept` なし、または `*/*`） | 204 | 204 |
| `DELETE`（`Accept: application/json`） | 204 | **406** |

生成された `TodosApi` の DELETE には、`produces = ["application/problem+json"]` だけが付いています。定義の DELETE のレスポンスで、本文があるのが 404（`application/problem+json`）だけだからです。
Spring は `Accept` と `produces` が合わないリクエストを、処理を呼ぶ前に 406 で断ります。移行前のコードには `produces` がなかったので、この確認がありませんでした。

ほかの操作（GET / POST / PUT）は、`produces` に `application/json` が入っているので、`Accept: application/json` でも問題ありません。
9 章で生成した TypeScript のクライアントは `Accept` ヘッダを付けない（ブラウザや Node.js の既定の `*/*` になる）ので、影響はありません。

`Accept: application/json` を付けて DELETE する連携先がある場合は、定義の DELETE の 404 に `application/json` も足すと、生成される `produces` に `application/json` が入り、204 が返るようになります。

```yaml
        "404":
          description: Todo が存在しない
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ProblemDetail"
            application/json:
              schema:
                $ref: "#/components/schemas/ProblemDetail"
```

ただしその場合も、実際の 404 は `application/problem+json` で返るので、定義と実際の挙動が少しずれます。このハンズオンでは、定義が実際の挙動を正しく表しているほうを優先して、足さないことにします。
スキーマファーストでは、**定義の書き方がそのまま実行時の挙動（ここでは `produces`）になる** ことを覚えておいてください。

### 10-8. 定義とコードのずれを、コンパイラが見つける

スキーマファーストの一番の効果を、わざと定義を変えて確かめます（確かめたら元に戻してください）。

**`operationId` を変える**

`openapi.yaml` の `operationId: getTodo` を `findTodo` に変えて、`./gradlew compileKotlin` を実行します。次のようなエラーになります（行番号は、コードの書き方によって変わります）。

```text
e: .../TodoController.kt:12:1 Class 'TodoController' is not abstract and does not implement abstract member:
e: .../TodoController.kt:17:5 'getTodo' overrides nothing.
```

定義からメソッドが消え、新しいメソッドが実装されていないことを、コンパイラが教えてくれます。

**レスポンスに必須の項目を足す**

`TodoResponse` に `dueDate`（`type: string`、`format: date`）を足し、`required` にも加えます。次のようなエラーになります。

```text
e: .../TodoController.kt:39:33 No value passed for parameter 'dueDate'.
```

`toResponse()` で値を渡していない、つまり「定義では必ず返すことになっている項目を、コードが返していない」ことがわかります。

> **リクエストに項目を足したときは、エラーにならない**
> `CreateTodoRequest` に必須の項目を足しても、コンパイルは通ります。DTO には項目が増えますが、コントローラーがそれを使っていなくても、Kotlin の文法上は問題がないからです。
> 「受け取れるようになったけれど、まだ使っていない」状態は、コードレビューやテストで気づく必要があります。

コードファーストの 8 章では、こうしたずれは定義を書き出して差分を見るまでわかりませんでした（9-5）。スキーマファーストでは、**ビルドの時点で止まります**。

## これからの開発の流れ

```mermaid
flowchart LR
  a[openapi.yaml を直す] --> b[Pull Request で<br/>連携先と定義をレビュー]
  b --> c["./gradlew build<br/>（インターフェースと DTO を生成）"]
  c --> d[コンパイルエラーを<br/>手がかりに実装する]
  a --> e["連携先は mise run openapi:client で<br/>クライアントを作り直す"]
```

- API を変えるときは、**まず `openapi.yaml` を直します**。定義だけの Pull Request を先に出して、連携先と合意してから実装する、という進め方ができます。
- 定義が決まれば、サーバーの実装を待たずに、連携先はクライアントの生成やモックサーバー（9 章の Prism など）で開発を始められます。
- 生成されたコード（`build/generated/`）はコミットしません。ビルドのたびに定義から作られます。

## コードファーストと比べて、なくなったもの

| 8 章でやったこと | 10 章では |
| --- | --- |
| `@Operation(operationId = ...)`、`@Tag`（8-5） | `openapi.yaml` に書くだけ |
| `@ResponseStatus` で 200 が消えないようにした（8-5） | 不要（springdoc を使わない） |
| `@NotFoundResponse`、`@BadRequestResponse` の合成アノテーション（8-5、8-8） | 不要 |
| `ProblemDetail` のスキーマを直すカスタマイザー（8-6） | 不要（自分で書いたスキーマがそのまま使われる） |
| コードでは使わない `ValidationProblemDetail` クラス（8-8） | 不要（生成される） |
| `springdoc.default-produces-media-type` の設定（8-4） | 不要 |

その代わりに、OpenAPI の YAML を自分で書けるようになる必要があります。`x-field-extra-annotation` のように、YAML だけでは表しきれない部分を補う工夫が必要になることもあります。

## チェックポイント

- [ ] `./gradlew clean build` で、`openApiGenerate` のあとに `compileKotlin` が動き、テストが通る
- [ ] `TodoController` が `TodosApi` を実装していて、マッピングや OpenAPI の注釈が残っていない
- [ ] `TodoDtos.kt` と `OpenApiConfig.kt` がなくなっている
- [ ] http://localhost:8080/swagger-ui.html に、手で書いた定義が表示される
- [ ] `operationId` を変えると、コンパイルエラーになることを確かめた
- [ ] DELETE に `Accept: application/json` を付けると 406 になる理由を説明できる

```bash
git add -A && git commit -m "feat: openapi.yaml を正とするスキーマファーストに移行"
```

## さらに進めるなら

- `openapi.yaml` を lint する（[Redocly CLI](https://redocly.com/docs/cli/) の `redocly lint`）タスクを `mise.toml` に足し、CI でも実行する
- [oasdiff](https://github.com/oasdiff/oasdiff) で、main ブランチの `openapi.yaml` と比べて破壊的変更を検出する
- 定義が大きくなってきたら、`paths` や `components` を別ファイルに分けて `$ref` で参照する
