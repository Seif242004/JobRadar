package com.jobradar.identity.api;

import com.jobradar.identity.application.People;
import com.jobradar.identity.application.PeopleService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Who uses JobRadar and how full it is, administrators only. Read-only. */
@RestController
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final PeopleService people;

    public AdminController(PeopleService people) {
        this.people = people;
    }

    @GetMapping("/overview")
    public People.Overview overview() {
        return people.overview();
    }

    @GetMapping("/people")
    public People.Page people(@RequestParam(required = false) String q) {
        return people.people(q);
    }
}
