package com.example.todo.todo

import org.springframework.data.domain.Sort
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

class TodoNotFoundException(val id: Long) : RuntimeException("Todo $id not found")

@Service
@Transactional
class TodoService(private val repository: TodoRepository) {

    @Transactional(readOnly = true)
    fun findAll(): List<Todo> = repository.findAll(Sort.by("id"))

    @Transactional(readOnly = true)
    fun findById(id: Long): Todo =
        repository.findByIdOrNull(id) ?: throw TodoNotFoundException(id)

    fun create(title: String): Todo = repository.save(Todo(title = title))

    fun update(id: Long, title: String, completed: Boolean): Todo {
        val todo = findById(id)
        todo.title = title
        todo.completed = completed
        todo.updatedAt = Instant.now()
        return todo // 管理状態のエンティティなのでコミット時に UPDATE される
    }

    fun delete(id: Long) {
        repository.delete(findById(id))
    }
}
