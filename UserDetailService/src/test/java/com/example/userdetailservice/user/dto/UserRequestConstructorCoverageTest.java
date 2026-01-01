package com.example.userdetailservice.user.dto;

import com.example.userdetailservice.user.entities.Role;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.*;

/**
 * This test invokes the Kotlin synthetic constructor of UserRequest
 * that includes the (int mask, DefaultConstructorMarker) parameters.
 *
 * Goal: increase JaCoCo coverage for the <init>(..., I, DefaultConstructorMarker) overload
 * reported as missed in the aggregated report.
 */
public class UserRequestConstructorCoverageTest {

    @Test
    void syntheticConstructor_is_invoked_and_sets_fields() throws Exception {
        // Locate the synthetic constructor with signature:
        // (String, String, String, Role, String, Long, String, int, DefaultConstructorMarker)
        Class<?> clazz = UserRequest.class;
        Class<?> markerClass = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
        Constructor<?> ctor = clazz.getDeclaredConstructor(
                String.class, // fullName
                String.class, // email
                String.class, // organization
                Role.class,   // role
                String.class, // department
                Long.class,   // storageQuota
                String.class, // notes
                int.class,    // mask for default params
                markerClass   // DefaultConstructorMarker
        );
        ctor.setAccessible(true);

        // Build args; use mask = 0 to not apply defaults (still exercises synthetic ctor path)
        Object instance = ctor.newInstance(
                "John Doe",
                "john@example.com",
                "ACME",
                Role.MANAGER,
                "R&D",
                1024L,
                "n",
                0,      // mask: no defaults applied
                null    // DefaultConstructorMarker is always null at call sites
        );

        assertNotNull(instance);
        UserRequest req = (UserRequest) instance;
        assertEquals("John Doe", req.getFullName());
        assertEquals("john@example.com", req.getEmail());
        assertEquals("ACME", req.getOrganization());
        assertEquals(Role.MANAGER, req.getRole());
        assertEquals("R&D", req.getDepartment());
        assertEquals(1024L, req.getStorageQuota());
        assertEquals("n", req.getNotes());
    }

    @Test
    void syntheticConstructor_with_defaults_for_optional_params() throws Exception {
        // Same constructor, but set defaults for department, storageQuota, notes using mask bits 5,6,7.
        // Bits are 1-indexed per parameter position.
        // mask = (1<<4) | (1<<5) | (1<<6) = 16 + 32 + 64 = 112
        int maskDefaultsOptional = 16 + 32 + 64;

        Class<?> clazz = UserRequest.class;
        Class<?> markerClass = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
        Constructor<?> ctor = clazz.getDeclaredConstructor(
                String.class,
                String.class,
                String.class,
                Role.class,
                String.class,
                Long.class,
                String.class,
                int.class,
                markerClass
        );
        ctor.setAccessible(true);

        Object instance = ctor.newInstance(
                "Jane Doe",
                "jane@example.com",
                "ACME",
                Role.STAFF,
                "WILL_BE_DEFAULTED",
                9999L,
                "WILL_BE_DEFAULTED",
                maskDefaultsOptional,
                null
        );

        UserRequest req = (UserRequest) instance;
        assertEquals("Jane Doe", req.getFullName());
        assertEquals("jane@example.com", req.getEmail());
        assertEquals("ACME", req.getOrganization());
        assertEquals(Role.STAFF, req.getRole());
        // Optional fields should be defaulted to null by synthetic ctor when mask bits are set
        assertNull(req.getDepartment());
        assertNull(req.getStorageQuota());
        assertNull(req.getNotes());
    }
}
