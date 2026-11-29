package com.example.todo.todo

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateTodoRequest(
    @field:NotBlank
    @field:Size(max = 100)
    val title: String,
)

data class UpdateTodoRequest(
    @field:NotBlank
    @field:Size(max = 100)
    val title: String,
    val completed: Boolean,
)

data class TodoResponse(
    val id: Long,
    val title: String,
    val completed: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    companion object {
        fun from(todo: Todo) = TodoResponse(
            id = requireNotNull(todo.id),
            title = todo.title,
            completed = todo.completed,
            createdAt = todo.createdAt,
            updatedAt = todo.updatedAt,
        )
    }
}
