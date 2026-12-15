package com.voxbridge.auth;

import com.voxbridge.user.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class VoxBridgeUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public VoxBridgeUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return userRepository.findByEmailIgnoreCase(email)
                .map(VoxBridgeUserDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    public VoxBridgeUserDetails loadUserById(UUID userId) throws UsernameNotFoundException {
        return userRepository.findById(userId)
                .map(VoxBridgeUserDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }
}
