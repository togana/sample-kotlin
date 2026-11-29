package com.example.todo.todo

import com.example.todo.TestcontainersConfiguration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class TodoControllerTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val repository: TodoRepository,
) {

    @BeforeEach
    fun setUp() {
        repository.deleteAll()
    }

    @Test
    fun `Todo を作成して取得できる`() {
        mockMvc.post("/api/todos") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": "牛乳を買う"}"""
        }.andExpect {
            status { isCreated() }
            header { exists("Location") }
            jsonPath("$.title") { value("牛乳を買う") }
            jsonPath("$.completed") { value(false) }
        }

        mockMvc.get("/api/todos").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
        }
    }

    @Test
    fun `Todo を更新して削除できる`() {
        val id = repository.save(Todo(title = "掃除")).id

        mockMvc.put("/api/todos/$id") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": "掃除する", "completed": true}"""
        }.andExpect {
            status { isOk() }
            jsonPath("$.completed") { value(true) }
        }

        mockMvc.delete("/api/todos/$id").andExpect { status { isNoContent() } }
        mockMvc.get("/api/todos/$id").andExpect { status { isNotFound() } }
    }

    @Test
    fun `title が空だと 400 を返す`() {
        mockMvc.post("/api/todos") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": ""}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.title") { value("Bad Request") }
        }
    }

    @Test
    fun `存在しない Todo は 404 を返す`() {
        mockMvc.get("/api/todos/9999").andExpect {
            status { isNotFound() }
            jsonPath("$.title") { value("Todo Not Found") }
        }
    }

    @Test
    fun `バリデーションエラーでは errors にフィールドと理由が入る`() {
        mockMvc.post("/api/todos") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"title": ""}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.errors.length()") { value(1) }
            jsonPath("$.errors[0].field") { value("title") }
            jsonPath("$.errors[0].message") { isNotEmpty() }
        }
    }
}
