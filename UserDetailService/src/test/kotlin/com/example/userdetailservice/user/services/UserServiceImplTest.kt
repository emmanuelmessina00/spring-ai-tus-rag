package com.example.userdetailservice.user.services

import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserUpdateRequest
import com.example.userdetailservice.user.entities.Role
import com.example.userdetailservice.user.entities.UserEntity
import com.example.userdetailservice.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito
import org.mockito.Mockito.verify
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.*

class UserServiceImplTest {

    private val userRepository: UserRepository = Mockito.mock(UserRepository::class.java)
    private val service: UserService = UserServiceImpl(userRepository)

    private fun sampleRequest(email: String = "john.doe@example.com") = UserRequest(
        fullName = "John Doe",
        email = email,
        organization = "ACME",
        role = Role.MANAGER,
        department = "R&D",
        storageQuota = 1024L,
        notes = "notes"
    )

    private fun sampleEntity(id: UUID = UUID.randomUUID(), email: String = "john.doe@example.com") = UserEntity(
        id = id,
        fullName = "John Doe",
        email = email,
        organization = "ACME",
        role = Role.MANAGER,
        department = "R&D",
        storageQuota = 1024L,
        notes = "notes",
        createdAt = Instant.now(),
        updatedAt = Instant.now()
    )

    @Test
    fun `list clamps page and size and maps content`() {
        val e1 = sampleEntity(email = "a@ex.com")
        val e2 = sampleEntity(email = "b@ex.com")
        val pageable = PageRequest.of(0, 200) // expected after clamp (-1, 500)
        val page = PageImpl(listOf(e1, e2), pageable, 2)
        Mockito.`when`(userRepository.findAll(pageable)).thenReturn(page)

        val result = service.list(page = -1, size = 500)

        assertEquals(2, result.content.size)
        assertEquals(0, result.page)
        assertEquals(200, result.size)
        assertEquals(2, result.totalElements)
        assertEquals(1, result.totalPages)
        assertEquals("a@ex.com", result.content.first().email)
    }

    @Test
    fun `list with empty content maps to empty response`() {
        val pageable = PageRequest.of(2, 10)
        val page = PageImpl(listOf<UserEntity>(), pageable, 0)
        Mockito.`when`(userRepository.findAll(pageable)).thenReturn(page)
        val res = service.list(page = 2, size = 10)
        assertEquals(0, res.content.size)
        assertEquals(0, res.totalElements)
        assertEquals(0, res.totalPages)
        assertEquals(2, res.page)
        assertEquals(10, res.size)
    }

    @Test
    fun `get returns user when present`() {
        val id = UUID.randomUUID()
        val entity = sampleEntity(id)
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.of(entity))

        val resp = service.get(id)

        assertEquals(id, resp.id)
        assertEquals(entity.email, resp.email)
    }

    @Test
    fun `get throws NOT_FOUND when missing`() {
        val id = UUID.randomUUID()
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.empty())

        val ex = assertThrows<ResponseStatusException> { service.get(id) }
        assertEquals(HttpStatus.NOT_FOUND, ex.statusCode)
    }

    @Test
    fun `create saves new user`() {
        val req = sampleRequest()
        Mockito.`when`(userRepository.existsByEmail(req.email)).thenReturn(false)
        val saved = sampleEntity(email = req.email)
        Mockito.`when`(userRepository.save(Mockito.any(UserEntity::class.java))).thenReturn(saved)

        val resp = service.create(req)

        assertEquals(saved.id, resp.id)
        assertEquals(req.email, resp.email)
        verify(userRepository).save(Mockito.any(UserEntity::class.java))
    }

    @Test
    fun `create maps all request fields`() {
        val req = UserRequest(
            fullName = "Jane Roe",
            email = "jane@example.com",
            organization = "Org",
            role = Role.ADMIN,
            department = "Ops",
            storageQuota = 2048L,
            notes = "hello"
        )
        Mockito.`when`(userRepository.existsByEmail(req.email)).thenReturn(false)
        Mockito.`when`(userRepository.save(Mockito.any(UserEntity::class.java))).thenAnswer { inv ->
            val ent = inv.arguments[0] as UserEntity
            assertEquals(req.fullName, ent.fullName)
            assertEquals(req.email, ent.email)
            assertEquals(req.organization, ent.organization)
            assertEquals(req.role, ent.role)
            assertEquals(req.department, ent.department)
            assertEquals(req.storageQuota, ent.storageQuota)
            assertEquals(req.notes, ent.notes)
            ent
        }
        val resp = service.create(req)
        assertEquals("jane@example.com", resp.email)
        assertEquals("Jane Roe", resp.fullName)
    }

    @Test
    fun `create throws CONFLICT when email exists`() {
        val req = sampleRequest()
        Mockito.`when`(userRepository.existsByEmail(req.email)).thenReturn(true)

        val ex = assertThrows<ResponseStatusException> { service.create(req) }
        assertEquals(HttpStatus.CONFLICT, ex.statusCode)
    }

    @Test
    fun `update applies changes when ok`() {
        val id = UUID.randomUUID()
        val entity = sampleEntity(id, email = "old@ex.com")
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.of(entity))
        Mockito.`when`(userRepository.save(entity)).thenAnswer { it.arguments[0] }

        val req = UserUpdateRequest(organization = "NewOrg", storageQuota = 2048L, notes = "updated")
        val resp = service.update(id, req)

        assertEquals("NewOrg", resp.organization)
        assertEquals(2048L, resp.storageQuota)
        assertEquals("updated", resp.notes)
        // Email/fullName are immutable in update path and should be unchanged
        assertEquals("old@ex.com", resp.email)
    }

    @Test
    fun `update without email change does not check duplicates`() {
        val id = UUID.randomUUID()
        val entity = sampleEntity(id, email = "same@ex.com")
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.of(entity))
        Mockito.`when`(userRepository.save(entity)).thenAnswer { it.arguments[0] }

        val req = UserUpdateRequest(organization = "Org2", storageQuota = 999, notes = "x")
        val resp = service.update(id, req)
        assertEquals("Org2", resp.organization)
        // existsByEmail must never be invoked by update(UserUpdateRequest)
        Mockito.verify(userRepository, Mockito.never()).existsByEmail(Mockito.anyString())
    }

    @Test
    fun `update ignores email conflicts and updates non-IAM fields only`() {
        val id = UUID.randomUUID()
        val entity = sampleEntity(id, email = "old@ex.com")
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.of(entity))
        Mockito.`when`(userRepository.save(entity)).thenAnswer { it.arguments[0] }

        val req = UserUpdateRequest(organization = "NewOrg", storageQuota = 2048L, notes = "x")
        val resp = service.update(id, req)
        assertEquals("NewOrg", resp.organization)
        assertEquals(2048L, resp.storageQuota)
        assertEquals("x", resp.notes)
        // Email should remain unchanged and repository.existsByEmail must not be called
        assertEquals("old@ex.com", resp.email)
        Mockito.verify(userRepository, Mockito.never()).existsByEmail(Mockito.anyString())
    }

    @Test
    fun `update throws NOT_FOUND when missing`() {
        val id = UUID.randomUUID()
        Mockito.`when`(userRepository.findById(id)).thenReturn(Optional.empty())

        val req = UserUpdateRequest(organization = "OrgZ")
        val ex = assertThrows<ResponseStatusException> { service.update(id, req) }
        assertEquals(HttpStatus.NOT_FOUND, ex.statusCode)
    }

    @Test
    fun `delete removes when exists`() {
        val id = UUID.randomUUID()
        Mockito.`when`(userRepository.existsById(id)).thenReturn(true)

        service.delete(id)

        verify(userRepository).deleteById(id)
    }

    @Test
    fun `delete throws NOT_FOUND when missing`() {
        val id = UUID.randomUUID()
        Mockito.`when`(userRepository.existsById(id)).thenReturn(false)

        val ex = assertThrows<ResponseStatusException> { service.delete(id) }
        assertEquals(HttpStatus.NOT_FOUND, ex.statusCode)
    }

    @Test
    fun `list clamps lower bound of size to 1`() {
        val pageable = PageRequest.of(0, 1)
        Mockito.`when`(userRepository.findAll(pageable)).thenReturn(PageImpl(emptyList(), pageable, 0))
        val res = service.list(page = 0, size = 0)
        assertEquals(1, res.size)
    }

    @Test
    fun `list clamps upper bound of size to 200`() {
        val pageable = PageRequest.of(0, 200)
        Mockito.`when`(userRepository.findAll(pageable)).thenReturn(PageImpl(emptyList(), pageable, 0))
        val res = service.list(page = 0, size = 1000)
        assertEquals(200, res.size)
    }
}
