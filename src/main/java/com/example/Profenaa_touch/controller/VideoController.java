package com.example.Profenaa_touch.controller;

import com.example.Profenaa_touch.Repository.EnrollmentRepository;
import com.example.Profenaa_touch.Repository.SubModuleRepository;
import com.example.Profenaa_touch.Repository.UserRepository;
import com.example.Profenaa_touch.entity.Course;
import com.example.Profenaa_touch.entity.Role;
import com.example.Profenaa_touch.entity.SubModule;
import com.example.Profenaa_touch.entity.User;
import com.example.Profenaa_touch.service.JwtService;

import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.io.*;

@RestController
@RequestMapping("/video")
public class VideoController {

    private final SubModuleRepository subModuleRepo;
    private final EnrollmentRepository enrollRepo;
    private final UserRepository userRepo;
    private final JwtService jwtService;

    public VideoController(SubModuleRepository subModuleRepo,
                           EnrollmentRepository enrollRepo,
                           UserRepository userRepo,
                           JwtService jwtService) {

        this.subModuleRepo = subModuleRepo;
        this.enrollRepo = enrollRepo;
        this.userRepo = userRepo;
        this.jwtService = jwtService;
    }

    @GetMapping("/stream/{subModuleId}")
    public ResponseEntity<Resource> streamVideo(
            @PathVariable Long subModuleId,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestHeader(value = "Range", required = false) String rangeHeader
    ) throws IOException {

        SubModule subModule = subModuleRepo.findById(subModuleId)
                .orElseThrow(() -> new RuntimeException("SubModule not found"));

        Course course = subModule.getModule().getCourse();
        boolean isFirstVideo = subModule.getOrderIndex() == 0;

        User user = null;

        /* ================= AUTH ================= */
        if (authHeader != null && authHeader.startsWith("Bearer ")) {

            String token = authHeader.substring(7);

            if (jwtService.isTokenValid(token)) {
                String email = jwtService.extractEmail(token);

                user = userRepo.findByEmail(email)
                        .orElseThrow(() -> new RuntimeException("User not found"));
            }
        }

        /* ================= ACCESS ================= */
        if (!isFirstVideo) {

            if (user == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            }

            if (user.getRole() != Role.ADMIN) {

                boolean enrolled = enrollRepo.existsByUser_IdAndCourse_Id(
                        user.getId(),
                        course.getId()
                );

                if (!enrolled) {
                    return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
                }
            }
        }

        File file = new File("uploads" + subModule.getVideoUrl());

        if (!file.exists()) {
            return ResponseEntity.notFound().build();
        }

        long fileLength = file.length();

        /* ================= NO RANGE (FIRST LOAD) ================= */
        if (rangeHeader == null) {

            return ResponseEntity.ok()
                    .contentType(MediaType.valueOf("video/mp4"))
                    .contentLength(fileLength)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .body(new InputStreamResource(
                            new BufferedInputStream(new FileInputStream(file))
                    ));
        }

        /* ================= RANGE HANDLING ================= */

        String[] ranges = rangeHeader.replace("bytes=", "").split("-");

        long start = Long.parseLong(ranges[0]);

        long end = (ranges.length > 1 && !ranges[1].isEmpty())
                ? Long.parseLong(ranges[1])
                : fileLength - 1;

        if (end >= fileLength) {
            end = fileLength - 1;
        }

        long contentLength = end - start + 1;

        RandomAccessFile raf = new RandomAccessFile(file, "r");
        raf.seek(start);

        InputStream inputStream = new BufferedInputStream(new InputStream() {

            long bytesRead = 0;

            @Override
            public int read() throws IOException {
                if (bytesRead >= contentLength) return -1;
                bytesRead++;
                return raf.read();
            }

            @Override
            public void close() throws IOException {
                raf.close();
                super.close();
            }
        });

        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .contentType(MediaType.valueOf("video/mp4"))
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE,
                        "bytes " + start + "-" + end + "/" + fileLength)
                .contentLength(contentLength)
                .body(new InputStreamResource(inputStream));
    }
}