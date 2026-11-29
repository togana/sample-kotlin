# 6. バリデーションとエラーレスポンス

## ゴール

- 存在しない Todo へのアクセスで 404 を返す
- エラーレスポンスを RFC 9457（Problem Details）形式に揃える

## 現状を確認する

```bash
curl -si localhost:8080/api/todos/999
```

```text
HTTP/1.1 500
Content-Type: application/json

{"timestamp":"2026-11-28T08:41:26.860Z","status":500,"error":"Internal Server Error","path":"/api/todos/999"}
```

```bash
curl -si -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{"title":""}'
```

```text
HTTP/1.1 400
Content-Type: application/json

{"timestamp":"2026-11-28T08:41:26.907Z","status":400,"error":"Bad Request","path":"/api/todos"}
```

問題は 2 つあります。

- 「存在しない」はクライアント側の誤りなのに、`TodoNotFoundException` が処理されずに 500（サーバーエラー）になっている
- レスポンスは Spring Boot 独自の形式で、何が悪かったのかもわからない

## Problem Details とは

HTTP API のエラーを表す標準形式（RFC 9457）です。`Content-Type: application/problem+json` で、次のような JSON を返します。

```json
{
  "type": "about:blank",
  "title": "Todo Not Found",
  "status": 404,
  "detail": "Todo 999 が見つかりません",
  "instance": "/api/todos/999"
}
```

`type`（既定値 `about:blank`）や `instance` は省略できるフィールドで、Spring は値がなければ出力しません。
Spring には `ProblemDetail` クラスが用意されているので、これを返すだけで済みます。
エラー形式が標準に沿っていると、OpenAPI 定義にも書きやすく、クライアント側の処理も共通化しやすくなります。

## 手順

### 6-1. 例外ハンドラを作る

`ApiExceptionHandler.kt`

```kotlin
package com.example.todo.todo

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(TodoNotFoundException::class)
    fun handleNotFound(e: TodoNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Todo ${e.id} が見つかりません").apply {
            title = "Todo Not Found"
        }
}
```

- **`@RestControllerAdvice`**: すべてのコントローラーに共通する例外処理を書く場所です。
- **`ResponseEntityExceptionHandler` を継承する**: Spring MVC 標準の例外（バリデーションエラー、JSON の読み込み失敗、未対応のメソッドなど）を、すべて Problem Details 形式で返すようになります。
- **独自の例外**: `@ExceptionHandler` で `ProblemDetail` に変換します。

### 6-2. 確認する

アプリを再起動して試します。

```bash
# 存在しない ID
curl -si localhost:8080/api/todos/999
```

```text
HTTP/1.1 404
Content-Type: application/problem+json

{"detail":"Todo 999 が見つかりません","status":404,"title":"Todo Not Found"}
```

```bash
# title が空
curl -s -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{"title":""}'
# => {"detail":"Invalid request content.","status":400,"title":"Bad Request"}

# title がない
curl -s -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{}'
# => {"detail":"Failed to read request","status":400,"title":"Bad Request"}
```

> **2 つの 400 の違い**
> `{"title":""}` は JSON としては読めたが、`@NotBlank` に違反したケースです（`MethodArgumentNotValidException`）。
> `{}` は `title: String`（null 非許容）を作れず、JSON を Kotlin のオブジェクトに変換する段階で失敗したケースです（`HttpMessageNotReadableException`）。
> Kotlin の null 安全性が入力チェックの一部を担っていることがわかります。

### 6-3. 演習：どのフィールドがなぜダメだったかを返す（任意）

今のバリデーションエラーは `"detail":"Invalid request content."` だけで、クライアントには **どのフィールドが、なぜダメだったのか** がわかりません。
画面に「タイトルを入力してください」のようなエラーを出したいフロントエンドにとっては、情報が足りない状態です。

ここでは、次のようなレスポンスを返すようにします。

```json
{
  "detail": "入力内容に誤りがあります",
  "status": 400,
  "title": "Bad Request",
  "errors": [
    { "field": "title", "message": "空白は許可されていません" }
  ]
}
```

Problem Details（RFC 9457）は、決められたフィールド（`type` / `title` / `status` / `detail` / `instance`）のほかに、**独自のフィールドを自由に追加してよい** ことになっています。ここでは `errors` を追加します。

#### 仕組み

`@Valid` のチェックで違反があると、Spring は `MethodArgumentNotValidException` を投げます。
6-1 で継承した `ResponseEntityExceptionHandler` は、この例外を `handleMethodArgumentNotValid` というメソッドで Problem Details に変換しています。**このメソッドをオーバーライド（上書き）** すれば、レスポンスの中身を変えられます。

違反の内容は、例外の `bindingResult.fieldErrors` に入っています。

| プロパティ | 中身の例 |
| --- | --- |
| `field` | `"title"`（違反したフィールド名） |
| `defaultMessage` | `"空白は許可されていません"`（`@NotBlank` などが用意しているメッセージ） |
| `rejectedValue` | `""`（送られてきた値） |

#### 手順

`ApiExceptionHandler.kt` を次のように書き換えます。

```kotlin
package com.example.todo.todo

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

/** バリデーションエラー 1 件分 */
data class FieldErrorDetail(
    val field: String,
    val message: String,
)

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

コードのポイントです。

- **`override fun handleMethodArgumentNotValid(...)`**：親クラスのメソッドを上書きしています。引数と戻り値の型は親クラスと同じにする必要があります。Java の `ResponseEntity<Object>` は、Kotlin では `ResponseEntity<Any>` と書きます。戻り値の `?` は「null を返してもよい」という意味で、親クラスがそう宣言しているので合わせています。
- **`ex.body`**：Spring がすでに作っている `ProblemDetail`（`status: 400`、`title: "Bad Request"` などが入ったもの）です。一から作らず、これに手を加えています。
- **`setProperty("errors", ...)`**：Problem Details に独自のフィールドを追加します。値はリストでもオブジェクトでもよく、Jackson が JSON に変換します。
- **`FieldErrorDetail`**：`Map` でも書けますが、data class にしておくと形がはっきりし、8 章の OpenAPI 定義にも載せやすくなります。
- **`it.defaultMessage ?: "不正な値です"`**：`defaultMessage` は Java 側で `null` になりうる（`String?`）ので、エルビス演算子でデフォルトの文言を用意しています。
- **`handleExceptionInternal(...)`**：親クラスが用意している、レスポンスを組み立てるメソッドです。ヘッダや Content-Type（`application/problem+json`）の設定を任せられます。

#### 確かめる

アプリを起動し直して、試します。

```bash
# title が空
curl -s -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d '{"title":""}'
```

```json
{"detail":"入力内容に誤りがあります","status":400,"title":"Bad Request","errors":[{"field":"title","message":"空白は許可されていません"}]}
```

```bash
# title が 101 文字
curl -s -X POST localhost:8080/api/todos -H 'Content-Type: application/json' -d "{\"title\":\"$(printf 'a%.0s' {1..101})\"}"
```

```json
{"detail":"入力内容に誤りがあります","status":400,"title":"Bad Request","errors":[{"field":"title","message":"0 から 100 の間のサイズにしてください"}]}
```

`{"title":"   "}`（スペースだけ）も `@NotBlank` に違反するので、同じエラーになります。PUT（更新）の `title` でも同じです。

> **`{}`（`title` がない）は変わらない**
> こちらは 6-2 で説明したとおり、JSON を Kotlin のオブジェクトに変換する段階で失敗するもの（`HttpMessageNotReadableException`）で、バリデーションの前に起きます。`"detail":"Failed to read request"` のままです。

#### メッセージの言語について

`"空白は許可されていません"` は、バリデーションのライブラリ（Hibernate Validator）が用意している日本語のメッセージです。言語は **リクエストの `Accept-Language` ヘッダ** で決まり、ヘッダがなければアプリを動かしている環境の言語になります。

```bash
curl -s -X POST localhost:8080/api/todos -H 'Accept-Language: en' -H 'Content-Type: application/json' -d '{"title":""}'
```

```json
{"detail":"入力内容に誤りがあります","status":400,"title":"Bad Request","errors":[{"field":"title","message":"must not be blank"}]}
```

ブラウザはふつう `Accept-Language` を送るので、利用者の言語に合わせたメッセージになります。
環境に関係なく決まった文言にしたい場合は、DTO の注釈にメッセージを書きます。

```kotlin
@field:NotBlank(message = "タイトルを入力してください")
@field:Size(max = 100, message = "タイトルは 100 文字以内にしてください")
val title: String,
```

#### テストを足す（7 章のあとで）

7 章で `TodoControllerTest` を作ったら、次のテストを足しておくと、`errors` の形が変わったときに気づけます。

```kotlin
@Test
fun `バリデーションエラーでは errors にフィールドと理由が入る`() {
    mockMvc.post("/api/todos") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"title": ""}"""
    }.andExpect {
        status { isBadRequest() }
        jsonPath("$.errors.length()") { value(1) }
        jsonPath("$.errors[0].field") { value("title") }
        jsonPath("$.errors[0].message") { isNotEmpty() }
    }
}
```

`message` は言語によって変わるので、文言そのものではなく「空でないこと」だけを確かめています。

> Kotlin では、関数名をバッククォートで囲むとスペースを含められます（7 章で説明します）。逆に、スペースのない日本語だけの名前をバッククォートで囲むと、エディタに「余計なバッククォート」（`RemoveRedundantBackticks`）と指摘されます。テスト名は、ほかのテストと同じくスペースを含む文にしておくと揃います。

## チェックポイント

- [ ] 存在しない ID で 404 と `application/problem+json` が返る
- [ ] バリデーションエラーで 400 が返る
- [ ] （6-3 をやった場合）バリデーションエラーのレスポンスに `errors` が入り、`field` と `message` がわかる

```bash
git add -A && git commit -m "feat: Problem Details でエラーレスポンスを統一"
```

次へ: [7. Testcontainers でテストを書く](07-testing.md)
