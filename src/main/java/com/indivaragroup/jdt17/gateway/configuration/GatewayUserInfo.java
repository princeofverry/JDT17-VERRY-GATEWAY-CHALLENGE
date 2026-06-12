package com.indivaragroup.jdt17.gateway.configuration;

import com.indivaragroup.jdt17.gateway.data.response.module.OauthDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.stream.Collectors;

@RequiredArgsConstructor
public class GatewayUserInfo implements UserDetails {

    private OauthDTO oauthDTO;

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return oauthDTO
                .getUsersOauthRoles()
                .stream()
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());
    }

    public GatewayUserInfo(OauthDTO oauthDTO) {
        this.oauthDTO = oauthDTO;
    }

    @Override
    public String getPassword() {
        return oauthDTO.getUsersOauthCredentials();
    }

    @Override
    public String getUsername() {
        return oauthDTO.getUsersOauthIDF().toString();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
