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

## 演習

- バリデーションエラーのとき、どのフィールドがなぜダメだったのかをレスポンスに含めてみましょう。
  `handleMethodArgumentNotValid` をオーバーライドし、`ex.bindingResult.fieldErrors` を `ProblemDetail.setProperty("errors", ...)` で追加します。

## チェックポイント

- [ ] 存在しない ID で 404 と `application/problem+json` が返る
- [ ] バリデーションエラーで 400 が返る

```bash
git add -A && git commit -m "feat: Problem Details でエラーレスポンスを統一"
```

次へ: [7. Testcontainers でテストを書く](07-testing.md)
