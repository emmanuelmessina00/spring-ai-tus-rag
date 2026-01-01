package com.example.demo.tus.services

import com.example.demo.tus.dto.FileShareDto
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileShareEntity
import com.example.demo.tus.entities.Permission
import com.example.demo.tus.exceptions.FileNotFoundException
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileShareRepository
import com.example.demo.user.client.UserDetailClient
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.*
import java.util.*

class FileSharingServiceImplTest {

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.BeforeEach
    fun beforeEach() { setAuth() }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() { org.springframework.security.core.context.SecurityContextHolder.clearContext() }

    private val fileRepo: FileRepository = mock()
    private val shareRepo: FileShareRepository = mock()
    private val userClient: UserDetailClient = mock()

    private val service: FileSharingService = FileSharingServiceImpl(fileRepo, shareRepo, userClient)

    private fun file(id: UUID = UUID.randomUUID()): FileEntity = FileEntity(id = id, ownerUserId = TEST_USER_ID)

    private fun share(
        file: FileEntity,
        userId: UUID = UUID.randomUUID(),
        permission: Permission = Permission.READ,
        id: UUID = UUID.randomUUID()
    ) = FileShareEntity(
        id = id,
        file = file,
        userId = userId,
        permission = permission
    )

    @Test
    fun `listShares returns list when file exists`() {
        val fileId = UUID.randomUUID()
        val f = file(fileId)
        // ACL: current user is owner, so canManageShares=true
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(f))
        val s1 = share(f, userId = UUID.randomUUID(), permission = Permission.READ)
        val s2 = share(f, userId = UUID.randomUUID(), permission = Permission.WRITE)
        whenever(shareRepo.findByFile_Id(fileId)).thenReturn(listOf(s1, s2))

        val result = service.listShares(fileId)

        assertEquals(2, result.size)
        assertTrue(result.any { it.permission == Permission.READ })
        assertTrue(result.any { it.permission == Permission.WRITE })
    }

    @Test
    fun `listShares throws when file not found`() {
        val fileId = UUID.randomUUID()
        whenever(fileRepo.existsById(fileId)).thenReturn(false)

        assertThrows<FileNotFoundException> { service.listShares(fileId) }
        verify(shareRepo, never()).findByFile_Id(any())
    }

    @Test
    fun `addShare throws when user does not exist`() {
        val fileId = UUID.randomUUID()
        val userId = UUID.randomUUID()
        val f = file(fileId)
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(f))
        whenever(userClient.exists(userId)).thenReturn(false)

        val ex = assertThrows<IllegalArgumentException> { service.addShare(fileId, userId, Permission.READ) }
        assertTrue(ex.message!!.contains("Target user not found"))
        verify(shareRepo, never()).save(any())
    }

    @Test
    fun `addShare creates new share when not present`() {
        val fileId = UUID.randomUUID()
        val userId = UUID.randomUUID()
        val f = file(fileId)
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(f))
        whenever(userClient.exists(userId)).thenReturn(true)
        whenever(shareRepo.existsByFile_IdAndUserId(fileId, userId)).thenReturn(false)
        val saved = share(f, userId = userId, permission = Permission.WRITE)
        whenever(shareRepo.save(any<FileShareEntity>())).thenReturn(saved)

        val dto = service.addShare(fileId, userId, Permission.WRITE)

        assertEquals(saved.id, dto.id)
        assertEquals(userId, dto.userId)
        assertEquals(Permission.WRITE, dto.permission)
        verify(shareRepo).save(check {
            assertEquals(fileId, it.file.id)
            assertEquals(userId, it.userId)
            assertEquals(Permission.WRITE, it.permission)
        })
    }

    @Test
    fun `addShare updates permission when already shared`() {
        val fileId = UUID.randomUUID()
        val userId = UUID.randomUUID()
        val f = file(fileId)
        val existing = share(f, userId = userId, permission = Permission.READ)
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(f))
        whenever(userClient.exists(userId)).thenReturn(true)
        whenever(shareRepo.existsByFile_IdAndUserId(fileId, userId)).thenReturn(true)
        whenever(shareRepo.findByFile_Id(fileId)).thenReturn(listOf(existing))
        whenever(shareRepo.save(existing)).thenReturn(existing.apply { permission = Permission.WRITE })

        val dto = service.addShare(fileId, userId, Permission.WRITE)

        assertEquals(Permission.WRITE, dto.permission)
        verify(shareRepo).save(existing)
    }

    @Test
    fun `deleteShare removes share when found`() {
        val fileId = UUID.randomUUID()
        val shareId = UUID.randomUUID()
        val f = file(fileId)
        val s = share(f, id = shareId)
        whenever(shareRepo.findByIdAndFile_Id(shareId, fileId)).thenReturn(s)

        service.deleteShare(fileId, shareId)

        verify(shareRepo).deleteById(shareId)
    }

    @Test
    fun `deleteShare throws when not found`() {
        val fileId = UUID.randomUUID()
        val shareId = UUID.randomUUID()
        whenever(shareRepo.findByIdAndFile_Id(shareId, fileId)).thenReturn(null)

        assertThrows<IllegalArgumentException> { service.deleteShare(fileId, shareId) }
        verify(shareRepo, never()).deleteById(any())
    }

    @Test
    fun `listSharedWith returns shares for user`() {
        val userId = TEST_USER_ID
        val f = file()
        val s1 = share(f, userId = userId, permission = Permission.READ)
        whenever(shareRepo.findByUserId(userId)).thenReturn(listOf(s1))

        val result: List<FileShareDto> = service.listSharedWith(userId)

        assertEquals(1, result.size)
        assertEquals(userId, result[0].userId)
        assertEquals(Permission.READ, result[0].permission)
    }
}