package com.devguard.organization;

import com.devguard.organization.dto.MemberDtos.ChangeRoleRequest;
import com.devguard.organization.dto.MemberDtos.MemberView;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/members")
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public List<MemberView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        return memberService.list(organizationId, CurrentUser.id(jwt));
    }

    @PatchMapping("/{userId}")
    public MemberView changeRole(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                 @PathVariable UUID userId, @Valid @RequestBody ChangeRoleRequest request,
                                 HttpServletRequest http) {
        return memberService.changeRole(organizationId, CurrentUser.id(jwt), userId, request.role(),
                http.getRemoteAddr());
    }

    /** Remover alguém — ou, se {userId} for o próprio usuário, sair da organização. */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID userId, HttpServletRequest http) {
        memberService.remove(organizationId, CurrentUser.id(jwt), userId, http.getRemoteAddr());
    }
}
