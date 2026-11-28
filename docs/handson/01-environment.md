# 1. 開発環境を用意する（mise / Docker）

## ゴール

- mise で、このリポジトリ専用の Java を使えるようにする
- Docker が動くことを確認する

## mise とは

mise は、言語ランタイム（Java、Node.js など）のバージョンをディレクトリ単位で切り替えるツールです。
asdf や nvm、sdkman の代わりになり、さらにタスクランナー（`mise run xxx`）も兼ねます。

リポジトリ直下に `mise.toml` を置くと、そのディレクトリに入ったときに指定のバージョンが自動で有効になります。
チームで同じバージョンを使えるのが利点です。

## 手順

### 1-1. mise の有効化を確認する

```bash
mise --version
```

シェルの設定（`~/.zshrc`）に `eval "$(mise activate zsh)"` が入っていない場合は追加し、シェルを開き直してください。

### 1-2. Java をインストールしてプロジェクトに固定する

リポジトリのルートで実行します。

```bash
mise use --pin java@temurin-25
```

`mise.toml` が作られ、次のように書かれます（バージョンは実行した時点の最新です）。

```toml
[tools]
java = "temurin-25.0.5.1+2.0.LTS"
```

`--pin` を付けると、「Temurin の 25 系の最新」を解決した結果の **正確なバージョン** が書き込まれます。
これで、誰がいつ `mise install` しても同じ JDK が入ります。

| コマンド | mise.toml に書かれる値 | 意味 |
| --- | --- | --- |
| `mise use java@temurin-25` | `"temurin-25"` | 25 系の最新。パッチが出ると、人によって違うバージョンが入りうる |
| `mise use --pin java@temurin-25` | `"temurin-25.0.5.1+2.0.LTS"` | このバージョンに固定 |

バージョンを上げたいときは、もう一度 `mise use --pin java@temurin-25` を実行すると、その時点の最新に書き換わります（候補は `mise ls-remote java | grep temurin-25` で見られます）。

確認します。

```bash
java -version
```

`openjdk version "25.x.x"` と表示されれば OK です。

> **mise.toml が信頼されていないと言われたら**
> `mise trust` を実行してください。他人が作った設定ファイルを勝手に実行しないための安全装置です。

### 1-3. Gradle と Kotlin は mise で入れない

Gradle と Kotlin は、mise ではなく **プロジェクト側で管理** します。

| 対象 | 管理するもの | 理由 |
| --- | --- | --- |
| Gradle | Gradle Wrapper（`./gradlew`） | `gradle/wrapper/gradle-wrapper.properties` にバージョンが書かれ、誰が実行しても同じ Gradle が使われる |
| Kotlin | Kotlin Gradle プラグインのバージョン（2 章で `gradle/libs.versions.toml` にまとめる） | コンパイラは Gradle プラグインとして取得される |

mise で持つのは「Gradle を動かすための JDK」だけ、と考えてください。

### 1-4. Docker を確認する

```bash
docker version --format '{{.Server.Version}}'
docker compose version
```

両方ともバージョンが出れば OK です。

## チェックポイント

- [ ] `java -version` で 25 系が表示される
- [ ] リポジトリ直下に `mise.toml` がある
- [ ] `docker compose version` が動く

```bash
git add mise.toml && git commit -m "chore: mise で Java 25 のバージョンを固定"
```

次へ: [2. Spring Boot プロジェクトを作る](02-project.md)
