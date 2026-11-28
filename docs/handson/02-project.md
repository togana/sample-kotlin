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
   さらに、このハンズオンの Kotlin 2.4.21 では、`@Entity` などが付いたクラスを `open` にする処理も行います（2-4 で詳しく見ます）。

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

### 2-4. エンティティが open になる仕組みを知る（設定は不要）

Hibernate は、遅延ロードのためにエンティティを継承したプロキシを作ります。
そのため、エンティティのクラスとプロパティは `final` ではなく `open` になっている必要があります。

Kotlin 2.4.21 では、`plugin.jpa` を入れるだけで `@Entity` / `@MappedSuperclass` / `@Embeddable` が付いたクラスが `open` になります。
**追加の設定は要りません。** 2-1 で Spring Initializr が生成した `build.gradle.kts` に何も書かれていないのも、そのためです。

#### 古い記事に出てくる `allOpen` について

ネット上の記事には、次の設定を `build.gradle.kts` に足すよう書いているものがよくあります。

```kotlin
allOpen {
	annotation("jakarta.persistence.Entity")
	annotation("jakarta.persistence.MappedSuperclass")
	annotation("jakarta.persistence.Embeddable")
}
```

これは、`plugin.jpa` がクラスを open にしなかった古い Kotlin のための設定です。
今のバージョンで書いても結果は変わらず、「なぜ必要なのか」と後から悩む原因になるだけなので、このハンズオンでは書きません。

> 古いプロジェクトでこの設定を見かけたら、`kotlin { ... }` の中ではなく **トップレベル** に置かれているのが正しい形です。
> `allOpen` は Kotlin のコンパイル設定ではなく、all-open コンパイラプラグインの設定だからです。

#### 本当に open になっているか確かめる

4 章でエンティティを作ったあとに、コンパイルされたクラスを `javap` で見ると確かめられます（4 章のチェックポイントにも入れています）。

```bash
./gradlew compileKotlin && javap -cp build/classes/kotlin/main com.example.todo.todo.Todo | head -3
```

`public class com.example.todo.todo.Todo` と表示されれば open です。`final` になっていると `public final class ...` と表示されます。

### 2-5. テスト用 PostgreSQL のバージョンを固定する

生成された `TestcontainersConfiguration.kt` は `postgres:latest` を使っています。
`latest` のままだと、ある日突然メジャーバージョンが上がってテストの挙動が変わる恐れがあります。

#### イメージの指定は細かさが選べる

Docker イメージの指定には、次のような段階があります。

| 指定 | 指すもの | 変わりうるもの |
| --- | --- | --- |
| `postgres:latest` | 最新版 | メジャーバージョンも変わる |
| `postgres:18` | 18 系の最新 | マイナーバージョン（18.7 → 18.8） |
| `postgres:18.7` | 18.7 | ベース OS（今は Debian 13 "trixie"。将来の既定が変わるかもしれない） |
| `postgres:18.7-trixie` | 18.7 + Debian 13 | **中身**（OS のセキュリティ更新などで、同じタグのまま作り直される） |
| `postgres:18.7-trixie@sha256:...` | ダイジェストで指定した 1 つのイメージ | 変わらない |

Docker のタグは「付け替えられるラベル」なので、`18.7-trixie` のように細かく書いても、公式イメージは同じタグのまま作り直されることがあります。
**中身まで完全に固定できるのは、ダイジェスト（`@sha256:...`）だけ** です。2-7 のロックファイルと同じ考え方を、Docker イメージにも当てはめるわけです。

このハンズオンでは、読みやすさのためにタグも残しつつ、ダイジェストで固定します。タグとダイジェストを両方書くと、Docker はダイジェストのほうを使い、タグは人間向けのメモの扱いになります。

#### ダイジェストを調べる

```bash
docker buildx imagetools inspect postgres:18.7-trixie --format '{{.Manifest.Digest}}'
```

```text
sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328
```

これは、Intel 用や Apple Silicon 用など、すべてのアーキテクチャをまとめた「インデックス」のダイジェストです。そのため、Mac でも CI の Linux（amd64）でも同じ指定で動きます。

> ダイジェストは手元で調べた最新の値を使ってください。上の値は 2026-11-28 時点のものです。

#### TestcontainersConfiguration.kt を書き換える

`src/test/kotlin/com/example/todo/TestcontainersConfiguration.kt` を開き、次のように変えます。

```kotlin
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	fun postgresContainer(): PostgreSQLContainer {
		return PostgreSQLContainer(
			DockerImageName.parse("postgres:18.7-trixie@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328")
				.asCompatibleSubstituteFor("postgres"),
		)
	}
}
```

`.asCompatibleSubstituteFor("postgres")` が必要なのは、Testcontainers の事情です。
Testcontainers は「渡されたイメージが本当に PostgreSQL か」を名前で確認します。「タグ＋ダイジェスト」の形だと名前を正しく読み取れず、次のエラーになります。

```text
Failed to verify that image 'postgres:18.7-trixie@sha256:...' is a compatible substitute for 'postgres'.
```

`asCompatibleSubstituteFor("postgres")` で「これは postgres イメージです」と明示すると、通るようになります。
ダイジェストだけ（`postgres@sha256:...`）を書く方法なら、この 1 行は要りません。ただ、どのバージョンなのかがコードから読めなくなるので、ここではタグも残しています。

`@ServiceConnection` を付けると、起動したコンテナの接続先（URL、ユーザー名、パスワード）を Spring Boot が自動で DataSource に設定します。

#### バージョンを上げるとき

ダイジェストで固定すると、セキュリティ更新も自動では入らなくなります。上げるときは、タグとダイジェストを一緒に書き換えます。

1. `docker buildx imagetools inspect postgres:18.8-trixie --format '{{.Manifest.Digest}}'` で新しいダイジェストを調べる
2. タグとダイジェストを書き換える（3 章の `compose.yaml` にも同じ指定があるので、両方を揃える）

> Renovate などの依存更新ツールを使うと、ダイジェストの更新 PR を自動で作れます。

### 2-6. バージョンを Version Catalog にまとめる

今の `build.gradle.kts` には、Kotlin のバージョン `2.4.21` が 3 回出てきます（`jvm`、`plugin.spring`、`plugin.jpa`）。
Kotlin を上げるときに 1 か所だけ直し忘れると、プラグインのバージョンがずれてビルドが壊れます。

Gradle の **Version Catalog** を使うと、バージョンと依存ライブラリの一覧を `gradle/libs.versions.toml` の 1 か所にまとめられます。
このファイル名で置くだけで Gradle が自動で読み込むので、`settings.gradle.kts` の変更は要りません。

`gradle/libs.versions.toml` を作ります。

```toml
[versions]
kotlin = "2.4.21"
spring-boot = "4.2.0"
spring-dependency-management = "1.1.7"

[libraries]
# バージョンは Spring Boot (dependency-management プラグイン) が決める
spring-boot-starter-actuator = { module = "org.springframework.boot:spring-boot-starter-actuator" }
spring-boot-starter-data-jpa = { module = "org.springframework.boot:spring-boot-starter-data-jpa" }
spring-boot-starter-flyway = { module = "org.springframework.boot:spring-boot-starter-flyway" }
spring-boot-starter-validation = { module = "org.springframework.boot:spring-boot-starter-validation" }
spring-boot-starter-webmvc = { module = "org.springframework.boot:spring-boot-starter-webmvc" }
flyway-database-postgresql = { module = "org.flywaydb:flyway-database-postgresql" }
kotlin-reflect = { module = "org.jetbrains.kotlin:kotlin-reflect" }
jackson-module-kotlin = { module = "tools.jackson.module:jackson-module-kotlin" }
postgresql = { module = "org.postgresql:postgresql" }

# テスト用
spring-boot-starter-actuator-test = { module = "org.springframework.boot:spring-boot-starter-actuator-test" }
spring-boot-starter-data-jpa-test = { module = "org.springframework.boot:spring-boot-starter-data-jpa-test" }
spring-boot-starter-flyway-test = { module = "org.springframework.boot:spring-boot-starter-flyway-test" }
spring-boot-starter-validation-test = { module = "org.springframework.boot:spring-boot-starter-validation-test" }
spring-boot-starter-webmvc-test = { module = "org.springframework.boot:spring-boot-starter-webmvc-test" }
spring-boot-testcontainers = { module = "org.springframework.boot:spring-boot-testcontainers" }
kotlin-test-junit5 = { module = "org.jetbrains.kotlin:kotlin-test-junit5" }
testcontainers-junit-jupiter = { module = "org.testcontainers:testcontainers-junit-jupiter" }
testcontainers-postgresql = { module = "org.testcontainers:testcontainers-postgresql" }
junit-platform-launcher = { module = "org.junit.platform:junit-platform-launcher" }

[plugins]
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-spring = { id = "org.jetbrains.kotlin.plugin.spring", version.ref = "kotlin" }
kotlin-jpa = { id = "org.jetbrains.kotlin.plugin.jpa", version.ref = "kotlin" }
spring-boot = { id = "org.springframework.boot", version.ref = "spring-boot" }
spring-dependency-management = { id = "io.spring.dependency-management", version.ref = "spring-dependency-management" }
```

| セクション | 書くもの |
| --- | --- |
| `[versions]` | バージョン番号に名前を付けたもの。`version.ref = "kotlin"` のように参照する |
| `[libraries]` | 依存ライブラリ。`module = "グループ:名前"` |
| `[plugins]` | Gradle プラグイン |

`[libraries]` の多くにバージョンを書いていないのは、2-3 で説明したとおり、Spring Boot が互換性のあるバージョンを決めてくれるからです。
Spring Boot が管理していないライブラリ（8 章の springdoc など）だけ、`version.ref` でバージョンを付けます。

`build.gradle.kts` の `plugins` と `dependencies` を、カタログを参照する形に書き換えます。

```kotlin
plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.kotlin.spring)
	alias(libs.plugins.spring.boot)
	alias(libs.plugins.spring.dependency.management)
	alias(libs.plugins.kotlin.jpa)
}

// group / version / java / repositories はそのまま

dependencies {
	implementation(libs.spring.boot.starter.actuator)
	implementation(libs.spring.boot.starter.data.jpa)
	implementation(libs.spring.boot.starter.flyway)
	implementation(libs.spring.boot.starter.validation)
	implementation(libs.spring.boot.starter.webmvc)
	implementation(libs.flyway.database.postgresql)
	implementation(libs.kotlin.reflect)
	implementation(libs.jackson.module.kotlin)
	runtimeOnly(libs.postgresql)
	testImplementation(libs.spring.boot.starter.actuator.test)
	testImplementation(libs.spring.boot.starter.data.jpa.test)
	testImplementation(libs.spring.boot.starter.flyway.test)
	testImplementation(libs.spring.boot.starter.validation.test)
	testImplementation(libs.spring.boot.starter.webmvc.test)
	testImplementation(libs.spring.boot.testcontainers)
	testImplementation(libs.kotlin.test.junit5)
	testImplementation(libs.testcontainers.junit.jupiter)
	testImplementation(libs.testcontainers.postgresql)
	testRuntimeOnly(libs.junit.platform.launcher)
}
```

- TOML の名前の `-` は、Kotlin 側では `.` になります（`spring-boot-starter-webmvc` → `libs.spring.boot.starter.webmvc`）。
- IntelliJ IDEA では `libs.` と打つと補完が効きます。カタログを書き換えたら、Gradle の再読み込み（象のアイコン）を押してください。
- これで Kotlin を上げるときは `[versions]` の `kotlin = "..."` を 1 か所直すだけで、3 つのプラグインがすべて揃って上がります。

### 2-7. ロックファイルで推移的依存を固定する

`build.gradle.kts` に書いたのは直接使うライブラリだけですが、実際にはその依存の依存（**推移的依存**）が 190 個ほど使われます。
**ロックファイル** を作ると、推移的依存も含めた「実際に使われる全ライブラリとバージョン」がファイルに記録されます。

- 手元と CI で、確実に同じバージョンが使われる
- Spring Boot を上げたときなどに、裏で何が変わったかが **Pull Request の差分として見える**

`build.gradle.kts` の `repositories { ... }` の下に追加します。

```kotlin
dependencyLocking {
	lockAllConfigurations()
}
```

ロックファイルを書き出します。

```bash
./gradlew dependencies --write-locks
```

2 つのファイルができます。

| ファイル | 中身 |
| --- | --- |
| `gradle.lockfile` | プロジェクトの依存（推移的依存を含む）。1 行が 1 ライブラリ |
| `settings-gradle.lockfile` | `settings.gradle.kts` 側で解決するもの（今は空） |

`gradle.lockfile` を開くと、次のような行が並んでいます。

```text
org.springframework:spring-core:7.1.0=compileClasspath,productionRuntimeClasspath,runtimeClasspath,testCompileClasspath,testRuntimeClasspath
org.testcontainers:testcontainers:2.0.5=testCompileClasspath,testRuntimeClasspath
```

`=` の右は、そのライブラリを使う場面（コンパイル時、実行時、テスト時など）です。
どちらのファイルも手で編集せず、**コミットします**。

#### ロックファイルがあると何が起きるか

依存を変えたのにロックファイルを更新しないと、ビルドが止まります。8 章で依存を追加するときに、実際に次のようなエラーを見ることになります。

```text
> Resolved 'org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1' which is not part of the dependency lock state
```

カタログのバージョンを変えた場合はこうなります（例：Spring Boot の番号だけ変えたとき）。

```text
> Did not resolve 'org.flywaydb:flyway-core:12.11.0' which has been forced / substituted to a different version: '12.4.0'
```

依存を変えたら、必ずもう一度 `./gradlew dependencies --write-locks` を実行し、カタログとロックファイルを一緒にコミットする、と覚えておいてください。

> **差分を体験してみる（任意）**
> `libs.versions.toml` の `spring-boot` を `4.1.3` に変えて `--write-locks` を実行し、`git diff --stat` を見てください。
> Spring Boot の番号を 1 か所変えただけで、`gradle.lockfile` の約 100 行（全体の半分ほど）が書き換わります（spring-core が `7.1.0` → `7.0.11` など）。
> 確認したら `git checkout .` で元に戻します。

あるライブラリが、なぜそのバージョンになったのかを調べるときは、`dependencyInsight` が便利です。

```bash
./gradlew dependencyInsight --dependency spring-core --configuration runtimeClasspath
```

> **補足：プラグイン自体はロックされない**
> `lockAllConfigurations()` で固定されるのは、プロジェクトの依存です。Gradle プラグインのバージョンは、カタログの `[plugins]` に書いた番号で固定されます。

### 2-8. テストを実行する

```bash
./gradlew test
```

初回は Gradle 本体や依存ライブラリのダウンロードがあるので数分かかります。
`TodoApplicationTests` は Testcontainers で PostgreSQL を起動してからアプリを立ち上げるので、Docker が動いている必要があります。

```text
BUILD SUCCESSFUL
```

と出れば OK です。

> **Colima を使っている場合**
> Testcontainers が Docker を見つけられずに `Could not find a valid Docker environment` で失敗するときは、`~/.zshrc` などに次の 2 行を設定してください。
>
> ```bash
> export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
> export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
> ```

## チェックポイント

- [ ] `./gradlew test` が成功する
- [ ] `plugin.spring` / `plugin.jpa` がそれぞれ何のためにあるか説明できる
- [ ] 古い記事に出てくる `allOpen` 設定が、今は不要な理由を説明できる
- [ ] `build.gradle.kts` にバージョン番号が直接書かれていない（すべて `gradle/libs.versions.toml` にある）
- [ ] `gradle.lockfile` と `settings-gradle.lockfile` ができている

```bash
git add -A && git commit -m "chore: Version Catalog とロックファイルで依存を管理"
```

次へ: [3. Docker で DB を立てて接続する](03-database.md)
