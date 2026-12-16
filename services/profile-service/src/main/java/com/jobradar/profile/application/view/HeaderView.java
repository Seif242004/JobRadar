package com.jobradar.profile.application.view;

import com.jobradar.profile.domain.Education;
import com.jobradar.profile.domain.GroupDetail;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.Link;
import java.util.List;

public record HeaderView(
        String fullName,
        String headline,
        String email,
        String phone,
        String location,
        List<Link> links,
        List<Education> education,
        List<String> languages,
        List<GroupDetail> groups) {

    public static HeaderView of(HeaderValues v) {
        return new HeaderView(v.fullName(), v.headline(), v.email(), v.phone(), v.location(), v.links(),
                v.education(), v.languages(), v.groups());
    }
}
