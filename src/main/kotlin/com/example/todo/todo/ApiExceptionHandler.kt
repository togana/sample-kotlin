package com.example.todo.todo

import io.swagger.v3.oas.annotations.media.Schema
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

/**
 * 400（入力エラー）のレスポンスの形。OpenAPI 定義に載せるためだけのクラスで、コードからは使わない。
 * ProblemDetail の項目に、errors を足した形になる。
 */
@Schema(name = "ValidationProblemDetail", allOf = [ProblemDetail::class])
data class ValidationProblemDetail(
    @field:Schema(description = "バリデーションに違反したフィールドの一覧（JSON の形が正しくない場合などは含まれない）")
    val errors: List<FieldErrorDetail>? = null,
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
