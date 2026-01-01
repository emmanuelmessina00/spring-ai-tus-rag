package com.example.userdetailservice.user.services

import com.example.userdetailservice.user.dto.PageResponse
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserResponse
import com.example.userdetailservice.user.dto.UserUpdateRequest
import java.util.*

interface UserService {
    fun list(page: Int, size: Int): PageResponse<UserResponse>
    fun get(id: UUID): UserResponse
    fun create(req: UserRequest): UserResponse
    fun update(id: UUID, req: UserUpdateRequest): UserResponse
    fun delete(id: UUID)
}