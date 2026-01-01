package com.example.userdetailservice.user.controllers

import com.example.userdetailservice.user.dto.PageResponse
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserResponse
import com.example.userdetailservice.user.dto.UserUpdateRequest
import com.example.userdetailservice.user.services.UserService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import java.util.*

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "User APIs: CRUD operations for users")
class UserController(
    private val userService: UserService
) {
    private fun currentUserIdOrNull(): UUID? {
        val auth = SecurityContextHolder.getContext().authentication
        val jwt = auth?.principal as? Jwt
        val sub = jwt?.subject ?: return null
        return try {
            UUID.fromString(sub)
        } catch (_: Exception) {
            null
        }
    }

    @GetMapping
    @Operation(summary = "List users", description = "Paginated listing of users", tags = ["Users"])
    @PreAuthorize("hasRole('admin')")
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): PageResponse<UserResponse> = userService.list(page, size)

    @GetMapping("/{id}")
    @Operation(summary = "Get user by id", tags = ["Users"])
    @PreAuthorize("hasAnyRole('admin','serviceaccount-fileservice')")
    fun get(@PathVariable id: UUID): UserResponse = userService.get(id)

    @PostMapping
    @Operation(summary = "Create user", description = "Create a new business user", tags = ["Users"])
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('admin')")
    fun create(@Valid @RequestBody req: UserRequest): UserResponse = userService.create(req)

    @PutMapping("/{id}")
    @Operation(
        summary = "Update user (non-IAM fields)",
        description = "Updates only fields not managed by the IAM realm: organization, storageQuota, notes.",
        tags = ["Users"]
    )
    @PreAuthorize("hasRole('admin')")
    fun update(@PathVariable id: UUID, @Valid @RequestBody req: UserUpdateRequest): UserResponse = userService.update(id, req)

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete user", description = "Delete a user by id", tags = ["Users"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('admin')")
    fun delete(@PathVariable id: UUID) = userService.delete(id)

    @GetMapping("/me")
    @Operation(summary = "Get current user's profile", description = "Returns the business profile of the currently authenticated user", tags = ["Users"])
    @PreAuthorize("isAuthenticated()")
    fun me(): UserResponse {
        val id = currentUserIdOrNull()
            ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Missing user id")
        return userService.get(id)
    }
}
