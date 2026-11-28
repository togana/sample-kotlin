# 3. Docker で DB を立てて接続する

## ゴール

- Docker Compose で PostgreSQL を起動する
- Flyway でテーブルを作る
- `./gradlew bootRun` でアプリが起動し、ヘルスチェックが通る

## 手順

### 3-1. compose.yaml を作る

リポジトリのルートに `compose.yaml` を作ります。

```yaml
services:
  db:
    image: postgres:18.7-trixie@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328
    environment:
      POSTGRES_DB: todo
      POSTGRES_USER: todo
      POSTGRES_PASSWORD: todo
    ports:
      - "5432:5432"
    volumes:
      - db-data:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U todo -d todo"]
      interval: 5s
      timeout: 3s
      retries: 10

volumes:
  db-data:
```

ポイントは次のとおりです。

- **イメージを固定する**: 2-5 の `TestcontainersConfiguration.kt` と **同じ** タグとダイジェストを書きます。開発用の DB とテスト用の DB が同じイメージになるので、「テストでは通るのに手元では動かない」を防げます。Docker Compose はタグとダイジェストの両方を書いた形をそのまま理解するので、Testcontainers のような追加の指定は要りません。
- **ボリュームのマウント先**: PostgreSQL 18 の公式イメージから、データの置き場所が `/var/lib/postgresql/18/docker` に変わりました。マウント先は `/var/lib/postgresql` にします（17 以前の記事に多い `/var/lib/postgresql/data` ではありません）。
- **healthcheck**: DB が接続を受け付けられる状態になったかを Docker が判定できるようにします。次の `--wait` で使います。

### 3-2. DB を起動する

```bash
docker compose up -d --wait
```

`--wait` を付けると、healthcheck が healthy になるまでコマンドが待ちます。

```bash
docker compose ps
```

`STATUS` が `healthy` になっていれば OK です。

> **5432 番ポートが使用中と言われたら**
> ローカルに別の PostgreSQL が動いています。`lsof -i :5432` で確認して止めるか、`"15432:5432"` のようにホスト側のポートを変え、次の `application.yaml` の URL も合わせて変えてください。

`psql` で中に入ることもできます。

```bash
docker compose exec db psql -U todo -d todo -c 'select version();'
```

### 3-3. application.yaml を書く

`src/main/resources/application.properties` を削除し、代わりに `src/main/resources/application.yaml` を作ります（YAML のほうが階層が読みやすいため）。

```yaml
spring:
  application:
    name: todo
  datasource:
    url: jdbc:postgresql://localhost:5432/todo
    username: todo
    password: todo
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
```

| 設定 | 意味 |
| --- | --- |
| `ddl-auto: validate` | Hibernate にテーブルを作らせず、「エンティティとテーブルの定義が合っているか」だけ検証させる。テーブルは Flyway で作る |
| `open-in-view: false` | HTTP リクエストの間ずっと DB 接続を握り続ける機能を止める。意図しない遅延ロードを防ぐため、API では切っておくのが定番 |

> パスワードを直書きしているのはローカル開発用だからです。本番では環境変数（例: `SPRING_DATASOURCE_PASSWORD`）で上書きします。

### 3-4. Flyway でテーブルを作る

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

### 3-5. アプリを起動する

```bash
./gradlew bootRun
```

ログに次のような行が出ます。

```text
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
docker compose exec db psql -U todo -d todo -c '\d todos'
```

`flyway_schema_history` というテーブルもできています。Flyway が「どこまで適用したか」を記録するテーブルです。

確認できたら `Ctrl + C` でアプリを止めます。

### 3-6. mise のタスクにまとめる

毎回コマンドを打つのは面倒なので、`mise.toml` にタスクを追加します。

```toml
[tools]
java = "temurin-25.0.5.1+2.0.LTS"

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

`depends` を書くと、先にそのタスクが実行されます。

## 補足: Spring Boot の Docker Compose 連携

`spring-boot-docker-compose` という依存を追加すると、`bootRun` したときに Spring Boot が `compose.yaml` を見つけて自動で `docker compose up` し、接続情報も自動設定してくれます。
便利ですが、このハンズオンでは仕組みを理解するために、自分で起動して `application.yaml` に接続先を書く方法をとっています。

## チェックポイント

- [ ] `docker compose ps` で db が healthy
- [ ] `mise run dev` でアプリが起動し、`/actuator/health` が `UP`
- [ ] `\d todos` でテーブル定義が見える

```bash
git add -A && git commit -m "feat: PostgreSQL と Flyway を設定"
```

次へ: [4. エンティティとリポジトリ](04-entity.md)
