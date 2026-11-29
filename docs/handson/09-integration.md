# 9. OpenAPI で他システムと連携する

## ゴール

- OpenAPI 定義をファイルに書き出してリポジトリで管理する
- 定義から TypeScript のクライアントを生成し、API を呼び出す
- コードファーストとスキーマファーストの違いを理解し、連携の進め方を考える

## 連携の全体像

```mermaid
flowchart LR
  code[Kotlin コード] -->|springdoc| spec[openapi/openapi.yaml]
  spec -->|レビュー / 差分検知| pr[Pull Request]
  spec -->|openapi-generator| ts[TypeScript クライアント]
  spec -->|openapi-generator| other[他言語のクライアント]
  spec --> mock[モックサーバー]
```

連携相手（フロントエンド、他チーム、外部の会社）に渡すのはコードではなく、**`openapi.yaml` という契約** です。

## 手順

### 9-1. 定義をファイルに書き出す

アプリを起動した状態で、定義をファイルに保存します。`mise.toml` にタスクを追加しましょう。

```toml
[tasks."openapi:export"]
description = "起動中のアプリから OpenAPI 定義を書き出す"
run = "mkdir -p openapi && curl -sf http://localhost:8080/v3/api-docs.yaml -o openapi/openapi.yaml"
```

```bash
mise run dev                 # ターミナル 1
mise run openapi:export      # ターミナル 2
```

`openapi/openapi.yaml` は **コミットします**。
API を変えると Pull Request に定義の差分が出るので、「この変更で連携先が壊れないか」をレビューできるようになります。

### 9-2. Node.js を mise で入れる

生成したクライアントを動かすために Node.js を使います。

```bash
mise use --pin node@26
```

`mise.toml` の `[tools]` に `node = "26.13.1"` のように、その時点の 26 系の最新バージョンが追加されます。

> Node.js は偶数のメジャーバージョンが LTS（長期サポート版）になります。26 系は 2026 年 10 月に LTS になったので、これから使うなら 26 がおすすめです。

### 9-3. TypeScript クライアントを生成する

[openapi-generator](https://openapi-generator.tech/) は、OpenAPI 定義から 50 以上の言語のクライアントやサーバーのコードを生成するツールです。
Java 製ですが、Docker イメージを使えばインストールは不要です。

`mise.toml` に追加します。

```toml
[tasks."openapi:client"]
description = "OpenAPI 定義から TypeScript クライアントを生成する"
run = """
docker run --rm -v "$PWD:/local" openapitools/openapi-generator-cli:v7.28.0 generate \
  -i /local/openapi/openapi.yaml \
  -g typescript-fetch \
  -o /local/clients/typescript
"""
```

```bash
mise run openapi:client
```

`clients/typescript/` に次のファイルが生成されます。

```text
clients/typescript/
├── apis/TodosApi.ts          # @Tag(name = "todos") から
├── models/
│   ├── CreateTodoRequest.ts
│   ├── UpdateTodoRequest.ts
│   ├── TodoResponse.ts
│   └── ProblemDetail.ts
├── runtime.ts
└── index.ts
```

`apis/TodosApi.ts` を開くと、8 章で付けた `operationId` がそのままメソッド名になっています。

```ts
async listTodos(...): Promise<Array<TodoResponse>>
async createTodo(requestParameters: CreateTodoOperationRequest, ...): Promise<TodoResponse>
async updateTodo(requestParameters: UpdateTodoOperationRequest, ...): Promise<TodoResponse>
```

生成物はいつでも作り直せるので、`.gitignore` に追加しておきます。

```gitignore
clients/typescript/
```

> `-g typescript-fetch` を `-g kotlin` や `-g python`、`-g go` に変えると、その言語のクライアントが生成されます。
> 使える一覧は `docker run --rm openapitools/openapi-generator-cli:v7.28.0 list` で確認できます。

### 9-4. 生成したクライアントで API を呼ぶ

`clients/example.ts`

```ts
import { Configuration, TodosApi } from "./typescript";

const api = new TodosApi(new Configuration({ basePath: "http://localhost:8080" }));

async function main() {
  const created = await api.createTodo({ createTodoRequest: { title: "OpenAPI クライアントから作成" } });
  console.log("created:", created);

  const updated = await api.updateTodo({
    id: created.id,
    updateTodoRequest: { title: created.title, completed: true },
  });
  console.log("updated:", updated.completed);

  const todos = await api.listTodos();
  console.log("count:", todos.length);
}

main();
```

TypeScript を実行するために、[tsx](https://tsx.is/) を使います。tsx も mise でバージョンを固定しておきます。

```bash
mise use --pin npm:tsx@4
```

`mise.toml` の `[tools]` に `"npm:tsx" = "4.23.15"` のような行が追加されます。`npm:` を付けると、mise は npm のパッケージをツールとしてインストールします（Node.js は 9-2 で入れたものが使われます）。

アプリを起動した状態で実行します。

```bash
tsx clients/example.ts
```

> **`node clients/example.ts` ではダメなのか**
> Node.js 26 は、TypeScript のファイルを直接実行できます。ただしそれは **型の部分を消すだけ**（type stripping）で、次の 2 つの理由から、生成したクライアントは動きません（実際に試した結果です）。
>
> | 問題 | エラー |
> | --- | --- |
> | `from "./typescript"` のような、フォルダや拡張子なしの import を ES モジュールが受け付けない | `ERR_UNSUPPORTED_DIR_IMPORT` |
> | 生成されたコードが `constructor(private configuration: ...)` のような、型を消すだけでは JavaScript にならない書き方を使っている | `SyntaxError` |
>
> 1 つ目は、openapi-generator の `importFileExtension=.ts` オプションで import に拡張子を付ければ解決します。しかし 2 つ目は生成のオプションでは避けられず、Node.js 26 には変換まで行うフラグ（以前の `--experimental-transform-types`）もありません。
> tsx は、内部で esbuild を使って TypeScript を JavaScript に **変換** してから実行するので、どちらの問題も起きません。
>
> 自分で書く TypeScript が「型を消すだけで JavaScript になる書き方」（`enum` やコンストラクタ引数の `private` を使わない）で、import に `.ts` を付けていれば、`node ファイル名.ts` で実行できます。

```text
created: {
  id: 2,
  title: 'OpenAPI クライアントから作成',
  completed: false,
  createdAt: 2026-11-28T08:35:55.774Z,
  updatedAt: 2026-11-28T08:35:55.774Z
}
updated: true
count: 1
```

（ID や件数は、それまでに作った Todo によって変わります）

注目してほしい点があります。

- `createdAt` が文字列ではなく `Date` になっています（`format: date-time` から変換されています）。
- エディタで `api.` と打つと、メソッドや引数の型が補完されます。`title` を書き忘れるとコンパイルエラーになります。
- Kotlin の DTO → OpenAPI → TypeScript の型、と **型情報が言語をまたいで伝わっています**。これが OpenAPI 連携のいちばんの価値です。

### 9-5. 定義とコードのずれを防ぐ

> 10 章でスキーマファーストに切り替えると、定義から生成したインターフェースをコードが実装する形になるので、ずれはコンパイルの時点で見つかるようになります。ここで紹介するのは、コードファーストのままで続ける場合の対策です。

`openapi.yaml` を手で書き出していると、コードを変えたのに更新し忘れる、ということが起きます。対策の例です。

- **CI で差分を検知する**: CI でアプリを起動し、`mise run openapi:export` のあとに `git diff --exit-code openapi/openapi.yaml` を実行します。差分があれば CI を落とします。
- **Gradle で書き出す**: [springdoc-openapi-gradle-plugin](https://github.com/springdoc/springdoc-openapi-gradle-plugin) を使うと、`./gradlew generateOpenApiDocs` でアプリを起動して定義を保存するところまで自動化できます（起動には DB が必要です）。
- **破壊的変更を検知する**: [oasdiff](https://github.com/oasdiff/oasdiff) で main ブランチの定義と比べると、「必須フィールドの追加」「レスポンスのフィールド削除」など、連携先を壊す変更を検出できます。

## コードファーストとスキーマファースト

ここまでの方法は、コードを先に書いて定義を生成する **コードファースト** です。
逆に、`openapi.yaml` を先に書いて、そこからサーバーのコードを生成する **スキーマファースト**（API ファースト）という方法もあります。

| | コードファースト（このハンズオン） | スキーマファースト |
| --- | --- | --- |
| 正となるもの | Kotlin のコード | `openapi.yaml` |
| 始めやすさ | ◎ いつもどおりコードを書くだけ | △ OpenAPI の書き方を覚える必要がある |
| 定義の正確さ | △ 注釈で補わないとずれる（8 章で体験したとおり） | ◎ 定義どおりのインターフェースが生成される |
| 並行開発 | △ サーバーを実装するまで定義が確定しない | ◎ 定義だけ先に合意すれば、フロントや連携先はモックで先に進める |
| 向いている場面 | 社内向け、サーバー側主導、試作 | 他チームや社外との連携、公開 API、複数言語のクライアント |

「他のシステムとの連携」が主目的なら、最終的にはスキーマファーストのほうが向いていることが多いです。
進め方としては、次の流れが現実的です。

1. **今回のようにコードファーストで始める**（作りながら API の形を固める）
2. 書き出した `openapi/openapi.yaml` を正として、そちらを先に編集する運用に切り替える
3. openapi-generator の `kotlin-spring` ジェネレーター（Gradle プラグイン `org.openapi.generator`）で、コントローラーのインターフェースと DTO を生成し、`TodoController` はそれを実装する形にする

2 と 3 は、[10 章](10-schema-first.md) で実際に行います。kotlin-spring ジェネレーター（v7.28.0）の `useSpringBoot4` オプションで、このプロジェクト（Spring Boot 4.2、Jackson 3）に合うコードが生成できることを確かめています。

## 連携で使えるその他のツール

| ツール | 用途 |
| --- | --- |
| [Prism](https://github.com/stoplightio/prism) | `openapi.yaml` からモックサーバーを起動する。サーバーの実装前にフロント開発を始められる |
| [Redocly CLI](https://redocly.com/docs/cli/) | 定義の lint（命名規則や説明漏れのチェック）と、静的ドキュメントの生成 |
| [oasdiff](https://github.com/oasdiff/oasdiff) | 2 つの定義を比べて、破壊的変更を検出する |

## 完成形の mise.toml

```toml
[tools]
java = "temurin-25.0.5.1+2.0.LTS"
node = "26.13.1"
"npm:tsx" = "4.23.15"

[env]
# DB の接続情報（compose.yaml がここを参照する）
DB_PORT = "5432"
DB_NAME = "todo"
DB_USER = "todo"
DB_PASSWORD = "todo"

[tasks."db:up"]
description = "PostgreSQL を起動する"
run = "docker compose up -d --wait"

[tasks."db:down"]
description = "PostgreSQL を停止する"
run = "docker compose down"

[tasks.dev]
description = "アプリを起動する（DB は Spring Boot が起動・停止する）"
run = "./gradlew bootRun"

[tasks.test]
description = "テストを実行する"
run = "./gradlew test"

[tasks."openapi:export"]
description = "起動中のアプリから OpenAPI 定義を書き出す"
run = "mkdir -p openapi && curl -sf http://localhost:8080/v3/api-docs.yaml -o openapi/openapi.yaml"

[tasks."openapi:client"]
description = "OpenAPI 定義から TypeScript クライアントを生成する"
run = """
docker run --rm -v "$PWD:/local" openapitools/openapi-generator-cli:v7.28.0 generate \
  -i /local/openapi/openapi.yaml \
  -g typescript-fetch \
  -o /local/clients/typescript
"""
```

## チェックポイント

- [ ] `openapi/openapi.yaml` がコミットされている
- [ ] 生成した TypeScript クライアントで Todo を作成できた
- [ ] コードファーストとスキーマファーストのどちらで連携を進めるか、自分の状況に照らして考えた

```bash
git add -A && git commit -m "feat: OpenAPI 定義の書き出しとクライアント生成を追加"
```

## おつかれさまでした

さらに学ぶための課題の例です。

- 一覧 API にページング（`?page=0&size=20`）を付ける（Spring Data の `Pageable`）
- `completed` で絞り込む検索を追加する
- 8-8 の演習のあとで：生成したクライアントで 400 の `errors` を読み、画面に表示する
- アプリ自体を Docker イメージにする（`./gradlew bootBuildImage`）

次へ: [10. スキーマファーストに切り替える（kotlin-spring）](10-schema-first.md)
