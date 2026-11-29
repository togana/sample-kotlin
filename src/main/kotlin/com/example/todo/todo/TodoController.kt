package com.example.todo.todo

import com.example.todo.api.TodosApi
import com.example.todo.api.model.CreateTodoRequest
import com.example.todo.api.model.TodoResponse
import com.example.todo.api.model.UpdateTodoRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
class TodoController(private val service: TodoService) : TodosApi {

    override fun listTodos(): ResponseEntity<List<TodoResponse>> =
        ResponseEntity.ok(service.findAll().map { it.toResponse() })

    override fun getTodo(id: Long): ResponseEntity<TodoResponse> =
        ResponseEntity.ok(service.findById(id).toResponse())

    override fun createTodo(createTodoRequest: CreateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.create(createTodoRequest.title)
        return ResponseEntity
            .created(URI.create("/api/todos/${todo.id}"))
            .body(todo.toResponse())
    }

    override fun updateTodo(id: Long, updateTodoRequest: UpdateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.update(id, updateTodoRequest.title, updateTodoRequest.completed)
        return ResponseEntity.ok(todo.toResponse())
    }

    override fun deleteTodo(id: Long): ResponseEntity<Unit> {
        service.delete(id)
        return ResponseEntity.noContent().build()
    }
}

/** エンティティを、生成された DTO（API の形）に変換する */
private fun Todo.toResponse() = TodoResponse(
    id = requireNotNull(id),
    title = title,
    completed = completed,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
