package com.example.demo.tus.services;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Covers Kotlin synthetic default methods generated for FileService.downloadFileVersion.
 *
 * JaCoCo reported missing coverage for:
 * - com/example/demo/tus/services/FileService$DefaultImpls#downloadFileVersion$default
 * - com/example/demo/tus/services/FileService#downloadFileVersion$default
 *
 * This test invokes both helper methods reflectively. We do not need a real implementation; a
 * Mockito mock of FileService is sufficient because the Kotlin $default bridge dispatches to
 * service.downloadFileVersion(fileId, null) internally, which we stub.
 */
public class FileServiceDefaultMethodCoverageTest {

    @Test
    public void cover_DefaultImpls_and_Interface_default_methods() throws Exception {
        UUID fileId = UUID.randomUUID();
        byte[] bytes = new byte[]{1,2,3};

        // Mock the FileService implementation; stub the two-arg method with null version to return bytes
        FileService service = Mockito.mock(FileService.class);
        when(service.downloadFileVersion(eq(fileId), any())).thenReturn(new ByteArrayInputStream(bytes));

        // 1) Invoke the interface static bridge: FileService.downloadFileVersion$default(...)
        Method ifc = FileService.class.getDeclaredMethod(
                "downloadFileVersion$default",
                FileService.class,
                java.util.UUID.class,
                java.lang.Integer.class,
                int.class,
                java.lang.Object.class
        );
        ifc.setAccessible(true);
        Object r1 = ifc.invoke(null, service, fileId, null, 2, null);
        assertTrue(r1 instanceof InputStream);
        assertNotNull(r1);

        // 2) Invoke the DefaultImpls helper reflectively (if present in this Kotlin version)
        try {
            Class<?> defaultImpls = Class.forName("com.example.demo.tus.services.FileService$DefaultImpls");
            Method m = defaultImpls.getDeclaredMethod(
                    "downloadFileVersion$default",
                    FileService.class,
                    java.util.UUID.class,
                    java.lang.Integer.class,
                    int.class,
                    java.lang.Object.class
            );
            m.setAccessible(true);
            Object r2 = m.invoke(null, service, fileId, null, 2, null);
            assertTrue(r2 instanceof InputStream);
            assertNotNull(r2);
        } catch (ClassNotFoundException e) {
            // Some Kotlin/bytecode combinations may not generate DefaultImpls for interfaces.
            // It's fine; the interface static is covered above.
        }
    }
}
