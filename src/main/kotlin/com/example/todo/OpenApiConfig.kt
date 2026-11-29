package com.example.todo

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@OpenAPIDefinition(
    info = Info(title = "Todo API", version = "v1", description = "ハンズオン用の Todo API"),
)
class OpenApiConfig {

    /**
     * ProblemDetail のスキーマを、実際の JSON の形に合わせる。
     *
     * Spring は ProblemDetail の properties の中身をトップレベルに展開して出力する（Jackson の @JsonAnyGetter）。
     * springdoc はそれを知らずに properties という入れ子のフィールドとして書いてしまうので、
     * properties を消して「ほかのフィールドも並びうる」（additionalProperties）と書き直す。
     */
    @Bean
    fun problemDetailSchemaCustomizer() = OpenApiCustomizer { openApi ->
        openApi.components?.schemas?.get("ProblemDetail")?.let { schema ->
            schema.properties?.remove("properties")
            schema.additionalProperties = true
        }
    }
}
