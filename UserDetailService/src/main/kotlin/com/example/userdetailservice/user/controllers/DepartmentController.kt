package com.example.userdetailservice.user.controllers

import com.example.userdetailservice.user.repositories.UserRepository
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/departments")
@Tag(name = "Departments", description = "Department APIs: listing departments")
class DepartmentController(
    private val userRepository: UserRepository
) {
    @GetMapping
    @Operation(summary = "List departments", description = "Returns the list of distinct departments. No counts included.")
    @PreAuthorize("hasAnyRole('admin','serviceaccount-fileservice')")
    fun list(): List<String> = userRepository.findDistinctDepartments()
}
