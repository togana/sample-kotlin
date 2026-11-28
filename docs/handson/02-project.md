# 2. Spring Boot プロジェクトを作る

## ゴール

- Spring Initializr で Kotlin + Gradle のプロジェクトを生成する
- `build.gradle.kts` の中身を理解する
- テストが通る状態にする

## 手順

### 2-1. Spring Initializr からひな形を取得する

Web 画面（https://start.spring.io）でも作れますが、再現しやすいように `curl` で取得します。
リポジトリのルートで実行してください。

```bash
curl -fsS https://start.spring.io/starter.zip \
  -d type=gradle-project-kotlin \
  -d language=kotlin \
  -d bootVersion=4.2.0 \
  -d javaVersion=25 \
  -d groupId=com.example \
  -d artifactId=todo \
  -d name=todo \
  -d packageName=com.example.todo \
  -d dependencies=web,data-jpa,postgresql,flyway,validation,actuator,testcontainers \
  -o todo.zip
unzip -o todo.zip && rm todo.zip HELP.md
```

> **`curl: (22) ... 400` で失敗したら**
> Spring Initializr は、各系列の最新パッチ版しか受け付けません（4.2.1 が出ると 4.2.0 は指定できなくなります）。
> `bootVersion` を https://start.spring.io の既定値に変えるか、`-d bootVersion=...` の行ごと消してください。
> その場合、下の 2-3 で示すプラグインのバージョンも、手元の生成結果とは少し違う値になります。

| パラメータ | 意味 |
| --- | --- |
| `type=gradle-project-kotlin` | Gradle で、ビルドスクリプトを Kotlin DSL（`.kts`）で書く |
| `dependencies` | 使うスターター。`web`（Spring MVC）、`data-jpa`（DB アクセス）、`postgresql`（JDBC ドライバ）、`flyway`（マイグレーション）、`validation`（入力チェック）、`actuator`（ヘルスチェックなど）、`testcontainers`（テスト用 DB） |

### 2-2. 生成されたファイルを眺める

```text
build.gradle.kts           # ビルド設定
settings.gradle.kts        # プロジェクト名
gradlew, gradle/wrapper/   # Gradle Wrapper
src/main/kotlin/com/example/todo/TodoApplication.kt
src/main/resources/application.properties
src/test/kotlin/com/example/todo/
  ├── TestcontainersConfiguration.kt  # テスト用 PostgreSQL コンテナの定義
  ├── TestTodoApplication.kt          # コンテナ付きでアプリを起動するための main
  └── TodoApplicationTests.kt         # 起動できるかだけ確認するテスト
```

`TodoApplication.kt` がエントリポイントです。

```kotlin
@SpringBootApplication
class TodoApplication

fun main(args: Array<String>) {
    runApplication<TodoApplication>(*args)
}
```

`@SpringBootApplication` が付いたクラスのパッケージ（`com.example.todo`）以下が、コンポーネントスキャンの対象になります。

### 2-3. build.gradle.kts を読む

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"   // ①
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
    kotlin("plugin.jpa") version "2.4.21"      // ②
}
```

Kotlin で Spring を使うときに重要なプラグインが 2 つあります。

1. **`plugin.spring`（all-open）**
   Kotlin のクラスはデフォルトで `final`（継承不可）です。
   Spring は `@Transactional` などを実現するためにクラスを継承したプロキシを作るので、`@Component` や `@Transactional` などが付いたクラスを自動で `open` にします。
2. **`plugin.jpa`（no-arg）**
   JPA のエンティティには引数なしのコンストラクタが必要です。`@Entity` が付いたクラスに、それを自動で生成します。

依存関係の部分です。

```kotlin
implementation("org.springframework.boot:spring-boot-starter-webmvc")
implementation("org.jetbrains.kotlin:kotlin-reflect")
implementation("tools.jackson.module:jackson-module-kotlin")
```

- Spring Boot 4 から、スターターが細かく分かれました（`web` → `starter-webmvc`、Flyway は `starter-flyway` など）。
- JSON ライブラリは Jackson 3 になり、パッケージが `com.fasterxml.jackson` から `tools.jackson` に変わっています。
- `jackson-module-kotlin` は、Kotlin の data class や null 安全性を Jackson に理解させるためのモジュールです。

```kotlin
kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
    }
}
```

`-Xjsr305=strict` を付けると、Spring の API に付いている null 可否の注釈を Kotlin の型（`String` / `String?`）として厳密に扱います。

### 2-4. エンティティ用の all-open 設定を追加する

`plugin.jpa` は引数なしのコンストラクタを作りますが、クラスを `open` にはしません。
Hibernate は遅延ロードのためにエンティティを継承したプロキシを作るので、エンティティも `open` にしておきます。

`build.gradle.kts` の `kotlin { ... }` ブロックの下に追加してください。

```kotlin
allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}
```

### 2-5. テスト用 PostgreSQL のバージョンを固定する

`src/test/kotlin/com/example/todo/TestcontainersConfiguration.kt` を開き、`postgres:latest` を `postgres:18` に変えます。
`latest` のままだと、ある日突然メジャーバージョンが上がってテストの挙動が変わる恐れがあります。

```kotlin
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer {
        return PostgreSQLContainer(DockerImageName.parse("postgres:18"))
    }
}
```

`@ServiceConnection` を付けると、起動したコンテナの接続先（URL、ユーザー名、パスワード）を Spring Boot が自動で DataSource に設定します。

### 2-6. テストを実行する

```bash
./gradlew test
```

初回は Gradle 本体や依存ライブラリのダウンロードがあるので数分かかります。
`TodoApplicationTests` は Testcontainers で PostgreSQL を起動してからアプリを立ち上げるので、Docker が動いている必要があります。

```text
BUILD SUCCESSFUL
```

と出れば OK です。

## チェックポイント

- [ ] `./gradlew test` が成功する
- [ ] `plugin.spring` / `plugin.jpa` / `allOpen` がそれぞれ何のためにあるか説明できる

```bash
git add -A && git commit -m "Spring Initializr でプロジェクト作成"
```

次へ: [3. Docker で DB を立てて接続する](03-database.md)
