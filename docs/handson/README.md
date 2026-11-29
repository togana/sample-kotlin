# Kotlin × Spring Boot で作る Todo API ハンズオン

Kotlin と Spring Boot で Todo List の REST API を作ります。
後半では、OpenAPI 定義を使って他のシステムと連携する方法を試します。

## このハンズオンで作るもの

| メソッド | パス | 内容 |
| --- | --- | --- |
| GET | `/api/todos` | 一覧取得 |
| GET | `/api/todos/{id}` | 1 件取得 |
| POST | `/api/todos` | 作成 |
| PUT | `/api/todos/{id}` | 更新 |
| DELETE | `/api/todos/{id}` | 削除 |

```mermaid
flowchart LR
  client[curl / Swagger UI / 生成したクライアント] -->|HTTP| app[Spring Boot アプリ]
  app -->|JDBC| db[(PostgreSQL<br/>Docker)]
  app -->|/v3/api-docs| spec[openapi.yaml]
  spec -->|openapi-generator| gen[TypeScript クライアント]
```

## 使う技術

| 役割 | 技術 | 管理方法 |
| --- | --- | --- |
| ランタイム | Java 25 (Temurin) / Node.js 26 / tsx | mise |
| 言語 | Kotlin 2.4 | Gradle プラグイン（Version Catalog） |
| フレームワーク | Spring Boot 4.2 (Web MVC / Data JPA / Validation / Actuator) | Gradle |
| ビルド | Gradle 9 | Gradle Wrapper |
| 依存の固定 | Version Catalog + ロックファイル | `gradle/libs.versions.toml` / `gradle.lockfile` |
| DB | PostgreSQL 18.7（ダイジェストで固定） | Docker Compose（Spring Boot の Docker Compose 連携で自動起動） / Testcontainers |
| マイグレーション | Flyway | Gradle |
| テスト | JUnit 5 + Testcontainers | Gradle |
| API 定義 | springdoc-openapi (OpenAPI 3.1)。10 章からは手で書いた `openapi.yaml` | Gradle |
| コード生成 | openapi-generator（TypeScript クライアント / 10 章で kotlin-spring） | Docker / Gradle プラグイン |

> バージョンは 2026-11 時点で手順を実際に通したものです。新しいバージョンを使う場合は、[Spring Initializr](https://start.spring.io) の既定値に合わせてください。

## 目次

1. [開発環境を用意する（mise / Docker）](01-environment.md)
2. [Spring Boot プロジェクトを作る](02-project.md)
3. [Docker で DB を立てて接続する](03-database.md)
4. [エンティティとリポジトリ](04-entity.md)
5. [CRUD API を作る](05-api.md)
6. [バリデーションとエラーレスポンス](06-error-handling.md)
7. [Testcontainers でテストを書く](07-testing.md)
8. [OpenAPI 定義を出す（springdoc）](08-openapi.md)
9. [OpenAPI で他システムと連携する](09-integration.md)
10. [スキーマファーストに切り替える（kotlin-spring）](10-schema-first.md)

## 前提

- macOS（Linux でもほぼ同じ手順で進められます）
- Docker Desktop や Colima など、`docker compose` が使える環境
- [mise](https://mise.jdx.dev/) がインストール済み
- エディタは IntelliJ IDEA を推奨します（Community 版で十分です）

## 進め方のコツ

- 各章の最後に **チェックポイント** があります。そこまで動いたら `git commit` しておくと、あとで章ごとの差分を見返せます。
- コードはコピペでも動きますが、まず「なぜこう書くのか」の解説を読んでから貼るのがおすすめです。

## 完成時のディレクトリ構成

```text
.
├── mise.toml                  # ランタイム、環境変数（DB の接続情報）、タスク
├── compose.yaml               # PostgreSQL
├── build.gradle.kts
├── gradle.lockfile            # 推移的依存も含めたロックファイル（コミットする）
├── settings-gradle.lockfile
├── settings.gradle.kts
├── gradlew / gradle/wrapper/  # Gradle Wrapper
├── gradle/libs.versions.toml  # バージョンと依存の一覧（Version Catalog）
├── openapi/openapi.yaml       # API 定義（9 章で書き出し、10 章からは手で書く正の定義。コミットする）
├── clients/
│   ├── example.ts             # 生成クライアントの利用例
│   └── typescript/            # 生成されたクライアント（コミットしない）
└── src/
    ├── main/
    │   ├── kotlin/com/example/todo/
    │   │   ├── TodoApplication.kt
    │   │   ├── OpenApiConfig.kt         # 8 章で追加、10 章で削除
    │   │   └── todo/
    │   │       ├── Todo.kt
    │   │       ├── TodoRepository.kt
    │   │       ├── TodoDtos.kt          # 5 章で追加、10 章で削除（DTO は生成される）
    │   │       ├── TodoService.kt
    │   │       ├── TodoController.kt    # 10 章から、生成された TodosApi を実装する
    │   │       └── ApiExceptionHandler.kt
    │   └── resources/
    │       ├── application.yaml
    │       ├── static/swagger-ui.html   # 10 章で追加
    │       └── db/migration/V1__create_todos.sql
    └── test/kotlin/com/example/todo/
        ├── TestcontainersConfiguration.kt
        ├── TestTodoApplication.kt
        ├── TodoApplicationTests.kt
        └── todo/TodoControllerTest.kt

build/generated/openapi/          # 10 章：openapi.yaml から生成されるインターフェースと DTO（コミットしない）
```
