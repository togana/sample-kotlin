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
