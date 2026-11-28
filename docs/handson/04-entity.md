# 4. エンティティとリポジトリ

## ゴール

- `todos` テーブルに対応する JPA エンティティを Kotlin で書く
- Spring Data JPA のリポジトリを作る

ここからは `src/main/kotlin/com/example/todo/todo/` パッケージにファイルを置いていきます（機能単位でパッケージを分ける構成です）。

## 手順

### 4-1. エンティティ

`Todo.kt`

```kotlin
package com.example.todo.todo

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "todos")
class Todo(
    @Column(nullable = false, length = 100)
    var title: String,

    @Column(nullable = false)
    var completed: Boolean = false,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant = Instant.now()

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
}
```

#### なぜ data class にしないのか

Kotlin では「データの入れ物 = data class」と考えがちですが、**JPA エンティティに data class は使わない** のが定石です。

- data class の `equals` / `hashCode` は全プロパティで計算されます。`id` が保存前は `null`、保存後は値あり、と変わるので、`Set` に入れたあと見つからなくなるなどの問題が起きます。
- `toString` が関連エンティティをたどって、遅延ロードや無限ループを起こすことがあります。
- data class は `final` で、プロパティも `val` にしがちです。Hibernate はプロキシと書き換えを前提にしています。

そのため、普通の `class` に `var` で書き、`id` は DB 採番なので `null` 許容にしています。

#### 型の対応

| Kotlin | PostgreSQL |
| --- | --- |
| `Long?` + `GenerationType.IDENTITY` | `BIGINT GENERATED ALWAYS AS IDENTITY` |
| `String` + `length = 100` | `VARCHAR(100)` |
| `Boolean` | `BOOLEAN` |
| `Instant` | `TIMESTAMPTZ` |

`ddl-auto: validate` にしているので、テーブルやカラムがない、型が合わない、といったずれがあると起動時にエラーになります。
試しに `@Column(name = "titl", ...)` のようにカラム名を間違えて起動してみてください。次のエラーで起動が止まります。

```text
Schema validation: missing column [titl] in table [todos]
```

ただし、`validate` が見るのは「カラムがあるか」と「型の種類」だけです。`length = 100` を消しても（＝`VARCHAR(255)` 相当になっても）エラーにはなりません。
文字数の上限は DB の制約と、5 章で付ける `@Size` で守ります。

### 4-2. リポジトリ

`TodoRepository.kt`

```kotlin
package com.example.todo.todo

import org.springframework.data.jpa.repository.JpaRepository

interface TodoRepository : JpaRepository<Todo, Long>
```

インターフェースを宣言するだけで、Spring Data JPA が実装を自動生成します。
`save`、`findById`、`findAll`、`delete`、`count` などが最初から使えます。

`findByTitleContaining(keyword: String): List<Todo>` のようにメソッド名の規則に沿って宣言すると、検索クエリも自動で作られます（演習問題にどうぞ）。

## チェックポイント

- [ ] `mise run dev` で起動し、エラーが出ない（＝エンティティとテーブル定義が一致している）
- [ ] エンティティに data class を使わない理由を説明できる
- [ ] `Todo` が open になっている（2-4 で説明した確かめ方）

```bash
./gradlew compileKotlin && javap -cp build/classes/kotlin/main com.example.todo.todo.Todo | head -3
```

`public class com.example.todo.todo.Todo` と表示されれば OK です（`public final class` ではないこと）。

```bash
git add -A && git commit -m "feat: Todo エンティティとリポジトリを追加"
```

次へ: [5. CRUD API を作る](05-api.md)
