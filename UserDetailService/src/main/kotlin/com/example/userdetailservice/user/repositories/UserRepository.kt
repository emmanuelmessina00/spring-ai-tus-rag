package com.example.userdetailservice.user.repositories

import com.example.userdetailservice.user.entities.UserEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.util.*

interface UserRepository: JpaRepository<UserEntity, UUID> {
    fun existsByEmail(email: String): Boolean

    @org.springframework.data.jpa.repository.Query("select distinct u.department from UserEntity u where u.department is not null")
    fun findDistinctDepartments(): List<String>
}