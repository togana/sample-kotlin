package com.example.todo.todo

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
@RequestMapping("/api/todos")
@Tag(name = "todos", description = "Todo の操作")
class TodoController(private val service: TodoService) {

    @Operation(operationId = "listTodos", summary = "Todo 一覧を取得する")
    @GetMapping
    fun list(): List<TodoResponse> = service.findAll().map(TodoResponse::from)

    @Operation(operationId = "getTodo", summary = "Todo を 1 件取得する")
    @NotFoundResponse
    @GetMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    fun get(@PathVariable id: Long): TodoResponse = TodoResponse.from(service.findById(id))

    @Operation(operationId = "createTodo", summary = "Todo を作成する")
    @BadRequestResponse
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody request: CreateTodoRequest): ResponseEntity<TodoResponse> {
        val todo = service.create(request.title)
        return ResponseEntity
            .created(URI.create("/api/todos/${todo.id}"))
            .body(TodoResponse.from(todo))
    }

    @Operation(operationId = "updateTodo", summary = "Todo を更新する")
    @BadRequestResponse
    @NotFoundResponse
    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.OK)
    fun update(
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateTodoRequest,
    ): TodoResponse = TodoResponse.from(service.update(id, request.title, request.completed))

    @Operation(operationId = "deleteTodo", summary = "Todo を削除する")
    @NotFoundResponse
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: Long) {
        service.delete(id)
    }
}

/** 404 のレスポンスを OpenAPI に載せるための合成アノテーション */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ApiResponse(
    responseCode = "404",
    description = "Todo が存在しない",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemDetail::class))],
)
annotation class NotFoundResponse

/** 400 のレスポンスを OpenAPI に載せるための合成アノテーション */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@ApiResponse(
    responseCode = "400",
    description = "入力内容に誤りがある",
    content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ValidationProblemDetail::class))],
)
annotation class BadRequestResponse
