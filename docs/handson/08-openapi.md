# 8. OpenAPI 定義を出す（springdoc）

## ゴール

- springdoc-openapi で、コードから OpenAPI 定義を自動生成する
- Swagger UI で API を触る
- 自動生成された定義の不正確な部分を直す

## OpenAPI とは

REST API の仕様（パス、パラメータ、リクエスト・レスポンスの型、ステータスコード）を YAML や JSON で記述する標準フォーマットです。
定義があると、次のようなことができます。

- ドキュメント（Swagger UI など）の自動生成
- 各言語のクライアントコードの自動生成（9 章）
- モックサーバーの起動や、契約テスト

## 手順

### 8-1. 依存関係を追加する

2 章で作った Version Catalog に追加します。springdoc は Spring Boot が管理していないので、バージョンも書きます。

`gradle/libs.versions.toml`

```toml
[versions]
# ...既存の行の下に追加
springdoc = "3.2.1"

[libraries]
# ...既存の行の下に追加
springdoc-openapi-starter-webmvc-ui = { module = "org.springdoc:springdoc-openapi-starter-webmvc-ui", version.ref = "springdoc" }
```

`build.gradle.kts` の `dependencies` に追加します。

```kotlin
implementation(libs.springdoc.openapi.starter.webmvc.ui)
```

この状態でアプリを起動しようとすると、ロックファイルにない依存なのでビルドが止まります。

```text
> Resolved 'org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1' which is not part of the dependency lock state
```

ロックファイルを更新します。

```bash
./gradlew dependencies --write-locks
git diff --stat
```

`gradle.lockfile` に springdoc 本体と、`swagger-core` などの推移的依存が追加されたことがわかります。
`build.gradle.kts` に書いたのは 1 行だけですが、実際には十数個のライブラリが増えています。

> springdoc は、Spring Boot 4 系では **3.x** を使います（2.x は Spring Boot 3 用です）。
> 最新版は [Maven Central](https://central.sonatype.com/artifact/org.springdoc/springdoc-openapi-starter-webmvc-ui) で確認できます。

### 8-2. 何もせずに見てみる

アプリを再起動して、次の URL を開きます。

- Swagger UI: http://localhost:8080/swagger-ui.html
- OpenAPI 定義（JSON）: http://localhost:8080/v3/api-docs
- OpenAPI 定義（YAML）: http://localhost:8080/v3/api-docs.yaml

コントローラーと DTO を読み取って、定義が自動で作られています。
Swagger UI の「Try it out」から、実際に API を呼ぶこともできます。

`/v3/api-docs.yaml` の `components.schemas` を見ると、次のことがわかります。

```yaml
CreateTodoRequest:
  type: object
  properties:
    title:
      type: string
      maxLength: 100    # @Size(max = 100) から
      minLength: 0
  required:
  - title               # Kotlin の非 null 型 String から
```

`kotlin-reflect` が入っているので、springdoc は Kotlin の null 許容性（`String` か `String?` か）を読み取って `required` を判定しています。

### 8-3. 自動生成の問題点を確認する

よく見ると、実際の挙動と違う箇所があります。

| 問題 | 実際の挙動 | 自動生成された定義 |
| --- | --- | --- |
| POST のステータス | 201 | `"200"` |
| レスポンスの Content-Type | `application/json` | `'*/*'` |
| 404 / エラー形式 | `application/problem+json` で 404 を返す | 記載なし |
| `operationId` | — | `list`、`get` など Kotlin のメソッド名そのまま |
| タグ | — | `todo-controller`（クラス名由来） |

`operationId` は、生成されるクライアントのメソッド名になります。`get` や `delete` のような汎用的な名前では、生成されたクライアントで何の操作かわかりにくくなります。また、別のコントローラーに同じ名前のメソッドがあると `get_1` のように連番が付くので、明示しておきます。

**コードファースト（コードから定義を作る）方式では、コードから読み取れない情報を注釈で補う必要がある** という点が、ここでの学びです。

### 8-4. API 全体の情報を設定する

`src/main/kotlin/com/example/todo/OpenApiConfig.kt`

```kotlin
package com.example.todo

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import org.springframework.context.annotation.Configuration

@Configuration
@OpenAPIDefinition(
    info = Info(title = "Todo API", version = "v1", description = "ハンズオン用の Todo API"),
)
class OpenApiConfig
```

`application.yaml` に追記して、レスポンスの Content-Type を `application/json` にします。

```yaml
springdoc:
  default-produces-media-type: application/json
```

> **`springdoc:` は行頭から書く**
> `springdoc:` は、`spring:` と同じ **トップレベル** に置きます。`spring:` の下（2 文字下げ）に入れると、`spring.springdoc.default-produces-media-type` という存在しない設定として **エラーも出ずに無視され**、Content-Type が `*/*` のままになります。
>
> ```yaml
> spring:
>   application:
>     name: todo
>   # ...
>
> springdoc:                       # ← spring: と同じ位置（行頭）
>   default-produces-media-type: application/json
> ```

### 8-5. コントローラーに注釈を足す

`TodoController.kt` を次のように書き換えます。

```kotlin
package com.example.todo.todo

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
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
@Tag(name = "todos", description = "Todo の操作")
class TodoController(private val service: TodoService) {

    @Operation(operationId = "listTodos", summary = "Todo 一覧を取得する")
    @GetMapping
    fun list(): List<TodoResponse> = service.findAll().map(TodoResponse::from)

    @Operation(operationId = "getTodo", summary = "Todo を 1 件取得する")
    @NotFoundResponse
    @GetMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    fun get(@PathVariable id: Long): TodoResponse = TodoResponse.from(service.findById(id))

    @Operation(operationId = "createTodo", summary = "Todo を作成する")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody request: CreateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.create(request.title)
        return ResponseEntity
            .created(URI.create("/api/todos/${todo.id}"))
            .body(TodoResponse.from(todo))
    }

    @Operation(operationId = "updateTodo", summary = "Todo を更新する")
    @NotFoundResponse
    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    fun update(
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateTodoRequest,
    ): TodoResponse = TodoResponse.from(service.update(id, request.title, request.completed))

    @Operation(operationId = "deleteTodo", summary = "Todo を削除する")
    @NotFoundResponse
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: Long) {
        service.delete(id)
    }
}

/** 404 のレスポンスを OpenAPI に載せるための合成アノテーション */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ApiResponse(
    responseCode = "404",
    description = "Todo が存在しない",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemDetail::class))],
)
annotation class NotFoundResponse
```

変更点の解説です。

- **`@Tag(name = "todos")`**: 操作のグループ名です。生成されるクライアントのクラス名（`TodosApi`）になります。付けないと `TodoControllerApi` になります。
- **`@Operation(operationId = ...)`**: クライアントのメソッド名になる ID と、説明文を付けています。
- **`@ResponseStatus(HttpStatus.CREATED)`**: `ResponseEntity` を返すメソッドは、springdoc から実際のステータスが見えません。注釈で 201 だと教えています（実際の動作は `ResponseEntity.created` が決めるので、挙動は変わりません）。
- **`@NotFoundResponse`**: 404 を返しうる 3 つのメソッドに付ける合成アノテーションです。同じ `@ApiResponse` を何度も書かないために、Kotlin の `annotation class` にまとめています。
- **get / update の `@ResponseStatus(HttpStatus.OK)`**: これは springdoc の癖への対処です。`@ApiResponse` を明示すると、springdoc は自動生成の 200 を出さなくなります。`@ResponseStatus` で 200 を明示すると、両方が出力されます。外すとどうなるか、試してみてください。

### 8-6. ProblemDetail のスキーマを実際の形に直す

8-5 のあとで Swagger UI の 404 のところを開き、**Example Value** を見てください。次のように表示されます。

```json
{
  "type": "https://example.com/",
  "title": "string",
  "status": 0,
  "detail": "string",
  "instance": "https://example.com/",
  "properties": {
    "additionalProp1": "string"
  }
}
```

実際のレスポンスと比べると、形が違います。

```bash
curl -s localhost:8080/api/todos/999
```

```json
{"detail":"Todo 999 が見つかりません","status":404,"title":"Todo Not Found"}
```

| | `properties` | 追加のフィールド（6-3 の `errors` など） |
| --- | --- | --- |
| 定義（Swagger UI） | `"properties": { ... }` という入れ子がある | `properties` の中に入る |
| 実際のレスポンス | **出てこない** | **トップレベル** に並ぶ |

#### 原因：springdoc は Jackson の mixin を知らない

Spring は `ProblemDetail` を JSON にするとき、次の **Jackson の mixin** を使っています（Spring 本体の `ProblemDetailJacksonMixin`）。

```java
@JsonInclude(NON_EMPTY)                 // 値のないフィールド（type、instance など）は出力しない
public interface ProblemDetailJacksonMixin {
    @JsonAnyGetter                      // properties の中身を、トップレベルに展開して出力する
    Map<String, Object> getProperties();
}
```

一方 springdoc は、この mixin を知らずに `ProblemDetail` クラスの `getProperties()` だけを見るので、`properties` というふつうのフィールドがあると考えてしまいます。
**コードファースト（コードから定義を作る）方式では、こうした「シリアライズのときだけ起きる変換」が定義に反映されない** ことがある、という例です。

この定義のまま 9 章でクライアントを生成すると、クライアント側は `errors` を `problem.properties.errors` で読もうとしますが、実際には `problem.errors` にあるので読めません。

#### 直し方：OpenApiCustomizer でスキーマを書き換える

springdoc には、生成した定義を最後に書き換える `OpenApiCustomizer` という仕組みがあります。
`OpenApiConfig.kt` を次のように変えます。

```kotlin
package com.example.todo

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@OpenAPIDefinition(
    info = Info(title = "Todo API", version = "v1", description = "ハンズオン用の Todo API"),
)
class OpenApiConfig {

    /**
     * ProblemDetail のスキーマを、実際の JSON の形に合わせる。
     *
     * Spring は ProblemDetail の properties の中身をトップレベルに展開して出力する（Jackson の @JsonAnyGetter）。
     * springdoc はそれを知らずに properties という入れ子のフィールドとして書いてしまうので、
     * properties を消して「ほかのフィールドも並びうる」（additionalProperties）と書き直す。
     */
    @Bean
    fun problemDetailSchemaCustomizer() = OpenApiCustomizer { openApi ->
        openApi.components?.schemas?.get("ProblemDetail")?.let { schema ->
            schema.properties?.remove("properties")
            schema.additionalProperties = true
        }
    }
}
```

- **`OpenApiCustomizer`**：springdoc が定義を作り終わったあとに呼ばれる関数です。`@Bean` で登録すると、springdoc が自動で使います。
- **`schema.properties?.remove("properties")`**：間違って入っている `properties` フィールドを消します。
- **`schema.additionalProperties = true`**：「書かれていないフィールドも並んでよい」という意味です。Problem Details（RFC 9457）は独自のフィールドを足してよい決まりなので、仕様にも合っています。
- `type` や `instance` は、もともと `required` に入っていない（省略可）ので、そのままで実際の形（値がなければ出力されない）と合います。

アプリを再起動して `/v3/api-docs.yaml` を見ると、`ProblemDetail` は次のようになります。

```yaml
    ProblemDetail:
      type: object
      additionalProperties: true
      properties:
        type:
          type: string
          format: uri
        title:
          type: string
        status:
          type: integer
          format: int32
        detail:
          type: string
        instance:
          type: string
          format: uri
```

Swagger UI の Example Value からも `properties` が消えます。

> 9 章で TypeScript のクライアントを生成すると、`ProblemDetail` は次の型になります。`[key: string]: any` によって、`problem.errors` のように追加のフィールドを読めます。
>
> ```ts
> export interface ProblemDetail {
>     [key: string]: any | any;
>     type?: string;
>     title?: string;
>     status?: number;
>     detail?: string;
>     instance?: string;
> }
> ```

### 8-7. 確認する

アプリを再起動して、Swagger UI と `/v3/api-docs.yaml` を見直します。各操作のレスポンスが次のようになっていれば OK です。

| 操作 | レスポンス |
| --- | --- |
| `GET /api/todos` | 200 (`application/json`) |
| `POST /api/todos` | 201 (`application/json`) |
| `GET /api/todos/{id}` | 200 (`application/json`), 404 (`application/problem+json`) |
| `PUT /api/todos/{id}` | 200 (`application/json`), 404 (`application/problem+json`) |
| `DELETE /api/todos/{id}` | 204, 404 (`application/problem+json`) |

`components.schemas.ProblemDetail` に `properties` がなく、`additionalProperties: true` になっていることも確かめてください。

注釈を変えたらテストも流しておきましょう（`mise run test`）。挙動が変わっていないことを確認できます。

### 8-8. 演習：400（入力エラー）のレスポンスを定義に載せる（任意）

POST と PUT は、入力に誤りがあると 400 を返します。ところが、今の定義には 400 が載っていません。
6-3 でレスポンスに足した `errors` も含めて、400 のレスポンスを定義に載せます。

> この演習は、6-3 を済ませている前提です（`FieldErrorDetail` を使います）。

#### 400 のレスポンスの形

POST と PUT が返す 400 には、2 種類あります。

| 原因 | 例 | `errors` |
| --- | --- | --- |
| バリデーション違反（6-3） | `{"title":""}` | **ある** |
| JSON の形が正しくない（6-2） | `{}` や壊れた JSON | **ない** |

そこで、「`ProblemDetail` の項目に、省略できる `errors` を足したもの」を、新しいスキーマ `ValidationProblemDetail` として定義します。

```mermaid
classDiagram
  class ProblemDetail {
    type?
    title?
    status?
    detail?
    instance?
  }
  class ValidationProblemDetail {
    errors? : FieldErrorDetail[]
  }
  class FieldErrorDetail {
    field
    message
  }
  ProblemDetail <|-- ValidationProblemDetail : allOf
  ValidationProblemDetail --> FieldErrorDetail
```

#### 手順

**1. スキーマ用のクラスを作る**

`ApiExceptionHandler.kt` の `FieldErrorDetail` の下に、次のクラスを足します。`import io.swagger.v3.oas.annotations.media.Schema` も追加してください。

```kotlin
/**
 * 400（入力エラー）のレスポンスの形。OpenAPI 定義に載せるためだけのクラスで、コードからは使わない。
 * ProblemDetail の項目に、errors を足した形になる。
 */
@Schema(name = "ValidationProblemDetail", allOf = [ProblemDetail::class])
data class ValidationProblemDetail(
    @field:Schema(description = "バリデーションに違反したフィールドの一覧（JSON の形が正しくない場合などは含まれない）")
    val errors: List<FieldErrorDetail>? = null,
)
```

- **`allOf = [ProblemDetail::class]`**：OpenAPI の `allOf` で、「`ProblemDetail` の項目をすべて持ち、さらに `errors` も持つ」という意味になります。`type` や `title` などを書き写さずに済み、8-6 で直した `ProblemDetail` のスキーマもそのまま使われます。
- **`List<FieldErrorDetail>? = null`**：`?`（null 許容）にしているので、定義では `errors` が **省略できる** 項目になります。JSON の形が正しくない 400 には `errors` がないので、実際の挙動と一致します。
- **定義のためだけのクラス**：レスポンスは 6-3 のとおり `ProblemDetail` に `setProperty("errors", ...)` して作っているので、このクラスはコードからは使いません。そのことをコメントに書いておきます。

**2. 400 用の合成アノテーションを作る**

`TodoController.kt` の一番下、`NotFoundResponse` の下に足します。

```kotlin
/** 400 のレスポンスを OpenAPI に載せるための合成アノテーション */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ApiResponse(
    responseCode = "400",
    description = "入力内容に誤りがある",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ValidationProblemDetail::class))],
)
annotation class BadRequestResponse
```

8-5 の `@NotFoundResponse` と同じ作りで、スキーマが `ValidationProblemDetail` になっているところだけが違います。

**3. create と update に付ける**

```kotlin
    @Operation(operationId = "createTodo", summary = "Todo を作成する")
    @BadRequestResponse
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(...)

    @Operation(operationId = "updateTodo", summary = "Todo を更新する")
    @BadRequestResponse
    @NotFoundResponse
    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    fun update(...)
```

`create` と `update` は、どちらも 8-5 で `@ResponseStatus` を明示しているので、`@BadRequestResponse` を足しても 201 / 200 が消えることはありません。

#### 確かめる

アプリを起動し直して、`/v3/api-docs.yaml` を見ます。

| 操作 | レスポンス |
| --- | --- |
| `POST /api/todos` | 201 (`application/json`), **400** (`application/problem+json`) |
| `PUT /api/todos/{id}` | 200 (`application/json`), **400** (`application/problem+json`), 404 (`application/problem+json`) |

`components.schemas` に、次の 2 つが増えています。

```yaml
    FieldErrorDetail:
      type: object
      properties:
        field:
          type: string
        message:
          type: string
      required:
      - field
      - message
    ValidationProblemDetail:
      allOf:
      - $ref: "#/components/schemas/ProblemDetail"
      - type: object
        properties:
          errors:
            type: array
            description: バリデーションに違反したフィールドの一覧（JSON の形が正しくない場合などは含まれない）
            items:
              $ref: "#/components/schemas/FieldErrorDetail"
```

Swagger UI でも、POST と PUT の 400 の Example Value に `errors` が表示されます。

注釈を足しただけで挙動は変わらないので、`mise run test` も通るはずです。

#### クライアントからの使い方（9 章のあとで）

9 章で TypeScript のクライアントを生成すると、次の型ができます。

```ts
export interface ValidationProblemDetail {
    type?: string;
    title?: string;
    status?: number;
    detail?: string;
    instance?: string;
    errors?: Array<FieldErrorDetail>;
}
```

生成されたクライアントは、400 などのエラーのときに `ResponseError` を投げます。レスポンスの本文をこの型として読むと、どのフィールドがダメだったかを画面に出せます。

```ts
import { Configuration, ResponseError, TodosApi, ValidationProblemDetailFromJSON } from "./typescript";

const api = new TodosApi(new Configuration({ basePath: "http://localhost:8080" }));

try {
  await api.createTodo({ createTodoRequest: { title: "" } });
} catch (e) {
  if (e instanceof ResponseError && e.response.status === 400) {
    const problem = ValidationProblemDetailFromJSON(await e.response.json());
    for (const err of problem.errors ?? []) {
      console.log(`${err.field}: ${err.message}`); // => title: must not be blank
    }
  }
}
```

Node.js から呼んだので、メッセージは英語（`must not be blank`）になりました。6-3 で見たとおり、メッセージの言語はリクエストのヘッダ（`Accept-Language`）で変わります。

## 演習

- 本番環境で Swagger UI を公開したくない場合は、`springdoc.swagger-ui.enabled: false` や `springdoc.api-docs.enabled: false` をプロファイルごとに設定します。

## チェックポイント

- [ ] Swagger UI から Todo を作成できる
- [ ] `/v3/api-docs.yaml` のステータスコードと Content-Type が実際の挙動と一致している
- [ ] `ProblemDetail` のスキーマが実際のレスポンスの形（追加のフィールドはトップレベル）と一致している
- [ ] （8-8 をやった場合）POST と PUT に 400 が載り、`ValidationProblemDetail` に `errors` がある

```bash
git add -A && git commit -m "feat: springdoc で OpenAPI 定義を公開"
```

次へ: [9. OpenAPI で他システムと連携する](09-integration.md)
