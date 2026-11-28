# 3. Docker で DB を立てて接続する

## ゴール

- DB の接続情報を mise の `[env]` の 1 か所にまとめる
- Docker Compose で PostgreSQL を起動する
- Flyway でテーブルを作る
- `./gradlew bootRun` でアプリが起動し、ヘルスチェックが通る

## 接続情報の流れ

```mermaid
flowchart LR
  mise["mise.toml<br/>[env]"] -->|環境変数| shell[シェル]
  shell -->|"${DB_USER} などを埋める"| compose[compose.yaml<br/>PostgreSQL コンテナ]
  shell -->|SPRING_DATASOURCE_*| spring[Spring Boot]
  spring -->|JDBC| compose
```

ユーザー名やパスワードを `compose.yaml` と `application.yaml` の両方に書くと、片方だけ変えて接続できなくなりがちです。
このハンズオンでは `mise.toml` の `[env]` に 1 回だけ書き、Docker Compose と Spring Boot の両方がそこを参照するようにします。

## 手順

### 3-1. 接続情報を mise の [env] にまとめる

`mise.toml` に `[env]` を追加します。

```toml
[tools]
java = "temurin-25.0.5.1+2.0.LTS"

[env]
# DB の接続情報（compose.yaml と Spring Boot の両方がここを参照する）
DB_PORT = "5432"
DB_NAME = "todo"
DB_USER = "todo"
DB_PASSWORD = "todo"

# Spring Boot は SPRING_DATASOURCE_* を spring.datasource.* として読む
SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:{{env.DB_PORT}}/{{env.DB_NAME}}"
SPRING_DATASOURCE_USERNAME = "{{env.DB_USER}}"
SPRING_DATASOURCE_PASSWORD = "{{env.DB_PASSWORD}}"
```

- **`[env]`**: mise が有効なディレクトリにいる間、ここに書いた環境変数がシェルに設定されます。ディレクトリを出ると消えます。
- **`{{env.DB_PORT}}`**: 上で定義した変数を参照できます（mise のテンプレート機能）。`DB_PORT` を変えれば、`SPRING_DATASOURCE_URL` も自動で変わります。
- **`SPRING_DATASOURCE_*`**: Spring Boot は、環境変数 `SPRING_DATASOURCE_URL` を設定 `spring.datasource.url` として読みます（relaxed binding という仕組みです）。本番でも同じ名前の環境変数を設定するだけで接続先を切り替えられるので、開発と本番で仕組みが揃います。

確認します。

```bash
mise env | grep -E 'DB_|SPRING_'
```

```text
export DB_NAME=todo
export DB_PASSWORD=todo
export DB_PORT=5432
export DB_USER=todo
export SPRING_DATASOURCE_PASSWORD=todo
export SPRING_DATASOURCE_URL='jdbc:postgresql://localhost:5432/todo'
export SPRING_DATASOURCE_USERNAME=todo
```

`echo $DB_USER` で `todo` と出れば、今のシェルにも設定されています。

> **パスワードを `mise.toml` に書いてよいのか**
> ここで書いているのは、手元の Docker の中だけで使う開発用の値なので、コミットして問題ありません。
> 本物の秘密情報（外部サービスの API キーなど）は、`mise.toml` ではなく `mise.local.toml` に書き、このファイルは `.gitignore` に追加してコミットしないようにします。mise は `mise.toml` と `mise.local.toml` の両方を読みます。

### 3-2. compose.yaml を作る

リポジトリのルートに `compose.yaml` を作ります。

```yaml
services:
  db:
    image: postgres:18.7-trixie@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328
    environment:
      POSTGRES_DB: ${DB_NAME:?mise の [env] で DB_NAME を設定してください}
      POSTGRES_USER: ${DB_USER:?mise の [env] で DB_USER を設定してください}
      POSTGRES_PASSWORD: ${DB_PASSWORD:?mise の [env] で DB_PASSWORD を設定してください}
    ports:
      - "${DB_PORT:-5432}:5432"
    volumes:
      - db-data:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U $${POSTGRES_USER} -d $${POSTGRES_DB}"]
      interval: 5s
      timeout: 3s
      retries: 10

volumes:
  db-data:
```

ポイントは次のとおりです。

- **`${DB_NAME:?メッセージ}`**: Docker Compose は、`${...}` をシェルの環境変数で埋めます。`:?` を付けると、変数がないときにメッセージを出して止まります。mise が有効になっていないシェルで実行すると、こうなります。

  ```text
  error while interpolating services.db.environment.POSTGRES_USER: required variable DB_USER is missing a value: mise の [env] で DB_USER を設定してください
  ```

- **`${DB_PORT:-5432}`**: `:-` は「変数がなければこの値を使う」という意味です。
- **`$${POSTGRES_USER}`**: `$$` は「Docker Compose では埋めずに、`$` をそのままコンテナに渡す」という意味です。healthcheck のコマンドはコンテナの中で動くので、コンテナの環境変数 `POSTGRES_USER` を使っています。
- **イメージを固定する**: 2-5 の `TestcontainersConfiguration.kt` と **同じ** タグとダイジェストを書きます。開発用の DB とテスト用の DB が同じイメージになるので、「テストでは通るのに手元では動かない」を防げます。Docker Compose はタグとダイジェストの両方を書いた形をそのまま理解するので、Testcontainers のような追加の指定は要りません。
- **ボリュームのマウント先**: PostgreSQL 18 の公式イメージから、データの置き場所が `/var/lib/postgresql/18/docker` に変わりました。マウント先は `/var/lib/postgresql` にします（17 以前の記事に多い `/var/lib/postgresql/data` ではありません）。
- **healthcheck**: DB が接続を受け付けられる状態になったかを Docker が判定できるようにします。次の `--wait` で使います。

環境変数がどう埋まったかは、次のコマンドで確かめられます。

```bash
docker compose config
```

### 3-3. DB を起動する

```bash
docker compose up -d --wait
```

`--wait` を付けると、healthcheck が healthy になるまでコマンドが待ちます。

```bash
docker compose ps
```

`STATUS` が `healthy` になっていれば OK です。

> **5432 番ポートが使用中と言われたら**
> ローカルに別の PostgreSQL が動いています。`lsof -i :5432` で確認して止めるか、`mise.toml` の `DB_PORT` を `"15432"` などに変えてください。`compose.yaml` のポートと `SPRING_DATASOURCE_URL` の両方に反映されます。

> **ユーザー名やパスワードを変えたら**
> PostgreSQL のイメージは、**ボリュームが空のとき（最初の起動時）だけ** `POSTGRES_USER` / `POSTGRES_PASSWORD` でユーザーを作ります。
> あとから `mise.toml` の値を変えても、すでにあるユーザーは変わりません。開発用のデータを消してよければ、`docker compose down -v`（ボリュームも削除）してから起動し直してください。

`psql` で中に入ることもできます。mise の環境変数をそのまま使えます。

```bash
docker compose exec db psql -U "$DB_USER" -d "$DB_NAME" -c 'select version();'
```

### 3-4. application.yaml を書く

`src/main/resources/application.properties` を削除し、代わりに `src/main/resources/application.yaml` を作ります（YAML のほうが階層が読みやすいため）。

```yaml
spring:
  application:
    name: todo
  # datasource（接続先）は環境変数 SPRING_DATASOURCE_* で渡す（mise.toml の [env] を参照）
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
```

接続先（`spring.datasource.*`）は、3-1 の環境変数で渡すので書きません。

| 設定 | 意味 |
| --- | --- |
| `ddl-auto: validate` | Hibernate にテーブルを作らせず、「エンティティとテーブルの定義が合っているか」だけ検証させる。テーブルは Flyway で作る |
| `open-in-view: false` | HTTP リクエストの間ずっと DB 接続を握り続ける機能を止める。意図しない遅延ロードを防ぐため、API では切っておくのが定番 |

> **テストは環境変数がなくても動く**
> 2 章の `TestcontainersConfiguration` は `@ServiceConnection` で、テスト用コンテナの接続先を自動で設定します。
> そのため、`SPRING_DATASOURCE_*` がない環境（CI など）でも `./gradlew test` は通ります。

### 3-5. Flyway でテーブルを作る

Flyway は `src/main/resources/db/migration/` にある SQL ファイルを、ファイル名のバージョン順に一度だけ実行します。

`src/main/resources/db/migration/V1__create_todos.sql` を作ります（`V1` の後ろはアンダースコア **2 つ** です）。

```sql
CREATE TABLE todos (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(100) NOT NULL,
    completed  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
```

一度適用したマイグレーションファイルは **書き換えてはいけません**。
Flyway はチェックサムで変更を検出し、エラーで起動を止めます。テーブルを変えたいときは `V2__...sql` を追加します。

### 3-6. アプリを起動する

```bash
./gradlew bootRun
```

ログに次のような行が出ます。接続先が、mise で組み立てた `SPRING_DATASOURCE_URL` になっていることを確認してください。

```text
org.flywaydb.core.FlywayExecutor    : Database: jdbc:postgresql://localhost:5432/todo (PostgreSQL 18.7)
o.f.core.internal.command.DbMigrate : Migrating schema "public" to version "1 - create todos"
o.f.core.internal.command.DbMigrate : Successfully applied 1 migration to schema "public", now at version v1
...
Tomcat started on port 8080 (http) with context path '/'
```

別のターミナルでヘルスチェックを叩きます。

```bash
curl -s localhost:8080/actuator/health
```

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

テーブルができているかも確認しておきましょう。

```bash
docker compose exec db psql -U "$DB_USER" -d "$DB_NAME" -c '\d todos'
```

`flyway_schema_history` というテーブルもできています。Flyway が「どこまで適用したか」を記録するテーブルです。

確認できたら `Ctrl + C` でアプリを止めます。

> **`Failed to configure a DataSource: 'url' attribute is not specified` で起動しないとき**
> `SPRING_DATASOURCE_URL` が設定されていない環境で起動しています。次のどれかに当てはまっていないか確認してください。
>
> - mise が有効になる前から開いていたシェル（`cd` し直すか、シェルを開き直す）
> - IntelliJ IDEA など IDE の実行ボタンから起動した（IDE は mise の環境変数を自動では読みません。ターミナルから `./gradlew bootRun` するか、IDE の mise プラグインを使ってください）

### 3-7. mise のタスクにまとめる

毎回コマンドを打つのは面倒なので、`mise.toml` にタスクを追加します。

```toml
[tools]
java = "temurin-25.0.5.1+2.0.LTS"

[env]
# DB の接続情報（compose.yaml と Spring Boot の両方がここを参照する）
DB_PORT = "5432"
DB_NAME = "todo"
DB_USER = "todo"
DB_PASSWORD = "todo"

# Spring Boot は SPRING_DATASOURCE_* を spring.datasource.* として読む
SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:{{env.DB_PORT}}/{{env.DB_NAME}}"
SPRING_DATASOURCE_USERNAME = "{{env.DB_USER}}"
SPRING_DATASOURCE_PASSWORD = "{{env.DB_PASSWORD}}"

[tasks."db:up"]
description = "PostgreSQL を起動する"
run = "docker compose up -d --wait"

[tasks."db:down"]
description = "PostgreSQL を停止する"
run = "docker compose down"

[tasks.dev]
description = "アプリを起動する"
depends = ["db:up"]
run = "./gradlew bootRun"
```

```bash
mise tasks        # タスク一覧
mise run dev      # DB を起動してからアプリを起動
```

- `depends` を書くと、先にそのタスクが実行されます。
- `mise run` で実行したタスクには、`[env]` の環境変数が必ず設定されます。シェルで mise が有効になっていなくても動くので、タスク経由で実行するのが確実です。

### 3-8. アプリを止めたら DB も止める

`mise run dev` は DB を起動してくれますが、アプリを `Ctrl + C` で止めても DB は動いたままです。
mise の **`depends_post`** を使うと、タスクが終わったあとに別のタスクを実行できます。

`mise.toml` に `db:stop` タスクを足し、`dev` に `depends_post` を追加します。

```toml
[tasks."db:stop"]
description = "PostgreSQL を一時停止する（データとコンテナは残す）"
run = "docker compose stop"

[tasks.dev]
description = "アプリを起動する"
depends = ["db:up"]
depends_post = ["db:stop"]
run = "./gradlew bootRun"
```

| キー | 意味 |
| --- | --- |
| `depends` | このタスクの **前に** 実行するタスク |
| `depends_post` | このタスクの **後に** 実行するタスク。`Ctrl + C` で止めたときも実行される |

試してみます。

```bash
mise run dev
```

アプリが起動したら `Ctrl + C` で止めます。最後に次のように表示され、DB も止まります。

```text
[db:stop] $ docker compose stop
 Container sample-kotlin-db-1 Stopping
 Container sample-kotlin-db-1 Stopped
```

```bash
docker compose ps -a
```

`STATUS` が `Exited (0)` になっていれば OK です。もう一度 `mise run dev` すれば、同じコンテナが再開します。

#### `down` ではなく `stop` にしている理由

| コマンド | コンテナ | データ（ボリューム） | 次の起動 |
| --- | --- | --- | --- |
| `docker compose stop` | 止めるだけで残す | 残る | 速い（止めたコンテナを再開するだけ） |
| `docker compose down` | 削除する | 残る（`-v` を付けなければ） | コンテナを作り直す |

アプリを止めるたびに実行されるので、軽い `stop` のほうが向いています。`db:down` は、きれいに片付けたいとき用に残しておきます。

> **シェルの `trap` では動かない**
> シェルスクリプトでよく使う `trap 'docker compose stop' EXIT` を `run` に書く方法は、mise のタスクでは動きません。
> `Ctrl + C` を押すと、mise がタスクのシェルごと止めてしまい、`trap` が実行されないためです。mise では `depends_post` を使います。

> **注意**
> 別のターミナルで `psql` などから DB を使っていても、`mise run dev` を止めると DB は止まります。
> `./gradlew test` は Testcontainers の DB を使うので影響しません。

## 補足: Spring Boot の Docker Compose 連携

`spring-boot-docker-compose` という依存を追加すると、`bootRun` したときに Spring Boot が `compose.yaml` を見つけて自動で `docker compose up` し、接続情報も自動設定してくれます。
便利ですが、このハンズオンでは仕組みを理解するために、自分で起動して接続先を環境変数で渡す方法をとっています。

## チェックポイント

- [ ] `mise env` に `DB_*` と `SPRING_DATASOURCE_*` が出る
- [ ] `docker compose ps` で db が healthy
- [ ] `mise run dev` でアプリが起動し、`/actuator/health` が `UP`
- [ ] `\d todos` でテーブル定義が見える
- [ ] `mise run dev` を `Ctrl + C` で止めると、DB も `Exited` になる

```bash
git add -A && git commit -m "feat: PostgreSQL と Flyway を設定"
```

次へ: [4. エンティティとリポジトリ](04-entity.md)
