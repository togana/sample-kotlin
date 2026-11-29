package com.example.todo.todo

import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

/** バリデーションエラー 1 件分 */
data class FieldErrorDetail(
    val field: String,
    val message: String,
)

@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(TodoNotFoundException::class)
    fun handleNotFound(e: TodoNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Todo ${e.id} が見つかりません").apply {
            title = "Todo Not Found"
        }

    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val problem = ex.body.apply {
            detail = "入力内容に誤りがあります"
            setProperty(
                "errors",
                ex.bindingResult.fieldErrors.map {
                    FieldErrorDetail(field = it.field, message = it.defaultMessage ?: "不正な値です")
                },
            )
        }
        return handleExceptionInternal(ex, problem, headers, status, request)
    }
}
