package com.soa.spiriponzi.controller;

import com.soa.spiriponzi.dto.ADDto;
import com.soa.spiriponzi.service.WithdrawService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import com.soa.spiriponzi.dto.RecoverPasswordDto;
import com.soa.spiriponzi.dto.ResetPasswordFormDto;
import com.soa.spiriponzi.dto.UpdateUserDto;
import com.soa.spiriponzi.dto.UserDto;
import com.soa.spiriponzi.model.User;
import com.soa.spiriponzi.service.TheoremReachCallbackService;
import com.soa.spiriponzi.service.OfferwallService;
import com.soa.spiriponzi.service.UserService;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.nio.charset.StandardCharsets;

@RequiredArgsConstructor
@Controller
public class AuthController {

	private static final int CPX_APP_ID = 23067;

	private final UserService userService;
	private final WithdrawService withdrawService;
	private final OfferwallService offerwallService;
	private final TheoremReachCallbackService theoremReachCallbackService;

	@Value("${app.public-base-url:https://www.spiriponzi.cloud}")
	private String publicBaseUrl = "";

	@Value("${app.google.enabled:false}")
	private boolean googleEnabled;

	@ModelAttribute("googleEnabled")
	public boolean googleEnabled() {
		return googleEnabled;
	}

	@GetMapping({"/", "/index"})
	public String home(){
		return "index";
	}

	@GetMapping("/faq")
	public String faq(){
		return "faq";
	}

	@GetMapping("/terms")
	public String terms() {
		return "terms";
	}

	@GetMapping("/privacy")
	public String privacy() {
		return "privacy";
	}

	@GetMapping("/ponzi-university")
	public String ponziUniversity() {
		return "ponzi-university";
	}

	@GetMapping("/universita-ponzi")
	public String legacyPonziUniversity() {
		return "redirect:/ponzi-university";
	}

	@GetMapping("/login")
	public String loginForm(Model model, HttpServletRequest request) {
		var session = request.getSession(false);
		boolean loginError = session != null && Boolean.TRUE.equals(session.getAttribute("loginError"));
		model.addAttribute("loginError", loginError);
		if (loginError) {
			session.removeAttribute("loginError");
		}
		return "login";
	}

	@GetMapping("register")
	public String showRegistrationForm(Model model,
			@RequestParam(value = "ref", required = false) String referralCode) {
		UserDto user = new UserDto();
		user.setReferralCode(referralCode);
		model.addAttribute("user", user);
		return "register";
	}

	@PostMapping("/register/save")
	public String registration(@Valid @ModelAttribute("user") UserDto user,
			BindingResult result,
			Model model){
		User existing = userService.findByEmail(user.getEmail());
		if (existing != null) {
			result.rejectValue("email", null, "There is already an account registered with this email");
		}
		if (user.getReferralCode() != null && !user.getReferralCode().isBlank()
				&& !userService.isValidReferralCode(user.getReferralCode())) {
			result.rejectValue("referralCode", null, "Referral code is not valid");
		}
		if (result.hasErrors()) {
			model.addAttribute("user", user);
			return "register";
		}
		userService.saveUser(user);
		return "redirect:/register?success";
	}

	@GetMapping("/activate")
	public String activateAccount(@RequestParam("token") String token) {
		return userService.activateAccount(token)
				? "redirect:/login?activated"
				: "redirect:/login?activationError";
	}

	@PostMapping("/resend-activation")
	public String resendActivationEmail(@RequestParam("email") String email) {
		userService.resendActivationEmail(email);
		return "redirect:/login?activationSent";
	}
	
	@PostMapping("/recover-password/save")
	public String recoverPassword(@Valid @ModelAttribute("password") RecoverPasswordDto password,
			BindingResult result,
			Model model){
		if (password.getEmail() != null && password.getConfirmEmail() != null
				&& !password.getEmail().trim().equalsIgnoreCase(password.getConfirmEmail().trim())) {
			result.rejectValue("confirmEmail", null, "Email addresses do not match");
		}
		if (result.hasErrors()) {
			model.addAttribute("password", password);
			return "recover-password";
		}
		userService.recoverPassword(password);
		return "redirect:/recover-password?success";
	}

	@GetMapping("/reset-password")
	public String resetPasswordForm(@RequestParam(value = "token", required = false) String token, Model model) {
		ResetPasswordFormDto password = new ResetPasswordFormDto();
		password.setToken(token);
		model.addAttribute("password", password);
		model.addAttribute("validToken", userService.isPasswordResetTokenValid(token));
		return "reset-password";
	}

	@PostMapping("/reset-password/save")
	public String resetPassword(@Valid @ModelAttribute("password") ResetPasswordFormDto password,
			BindingResult result, Model model) {
		if (password.getPassword() != null && password.getConfirmPassword() != null
				&& !password.getPassword().equals(password.getConfirmPassword())) {
			result.rejectValue("confirmPassword", null, "Passwords do not match");
		}
		if (result.hasErrors()) {
			model.addAttribute("validToken", userService.isPasswordResetTokenValid(password.getToken()));
			return "reset-password";
		}
		if (!userService.resetPassword(password.getToken(), password.getPassword())) {
			result.rejectValue("token", null, "This reset link is invalid or has expired.");
			model.addAttribute("validToken", false);
			return "reset-password";
		}
		return "redirect:/login?passwordReset";
	}

	@PostMapping("/user-data")
	public String updateUserStats(@Valid @ModelAttribute("updateUser") UpdateUserDto user,
			BindingResult result,
			Model model){
		String authenticatedEmail = SecurityContextHolder.getContext().getAuthentication().getName();
		User existing = userService.findByEmail(authenticatedEmail);
		if (existing == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}
		if (!authenticatedEmail.equals(user.getEmail())) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot update another account");
		}
		if (result.hasErrors()) {
			addProfileDetails(model, existing);
			return "profile";
		}
		userService.updateUser(user);
		return "redirect:/profile?success";
	}

	@GetMapping("/dashboard")
	public String dashboard(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		model.addAttribute("showSidebarAd", true);
		return "dashboard";
	}
	
	@GetMapping("/surf-ads")
	public String surfAds(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		List<ADDto> ads = userService.findAdsByUser(user.getId());
		model.addAttribute("ads", ads);
		return "surf-ads";
	}

	@GetMapping("/survey")
	public String survey(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		boolean theoremReachEnabled = theoremReachCallbackService.isConfigured();
		model.addAttribute("theoremReachEnabled", theoremReachEnabled);
		if (theoremReachEnabled) {
			model.addAttribute("theoremReachUrl",
					theoremReachCallbackService.createIframeUrl(user.getId().toString()));
		}
		model.addAttribute("cpxAppId", CPX_APP_ID);
		model.addAttribute("cpxExtUserId", user.getId().toString());
		model.addAttribute("cpxEmail", user.getEmail());
		model.addAttribute("cpxUsername", user.getEmail());
		return "survey";
	}

	@GetMapping({"/offerwall", "/adgem"})
	public String offerwall(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		boolean enabled = offerwallService.isConfigured();
		model.addAttribute("offerwallEnabled", enabled);
		model.addAttribute("offerwallCallbackUrl",
				publicBaseUrl.replaceAll("/+$", "") + "/callbacks/offerwall");
		if (enabled) {
			model.addAttribute("offerwallUrl", offerwallService.createSignedWallUrl(user.getId().toString()));
		}
		boolean earnwallEnabled = offerwallService.isEarnwallConfigured();
		model.addAttribute("earnwallEnabled", earnwallEnabled);
		if (earnwallEnabled) {
			model.addAttribute("earnwallPlacementKey", offerwallService.getEarnwallPlacementKey());
			model.addAttribute("earnwallUrl",
					offerwallService.createEarnwallWallUrl(user.getId().toString()));
		}
		return "offerwall";
	}

	@GetMapping("/academy")
	public String academy(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		return "academy";
	}

	@GetMapping("/scam-explorer")
	public String scamExplorer(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		return "scam-explorer";
	}

	@GetMapping("/withdraw-requests")
	public String withdrawRequests(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		return "withdraw-requests";
	}

	@GetMapping("/recover-password")
	public String recoverPassword(Model model) {
		RecoverPasswordDto password = new RecoverPasswordDto();
		model.addAttribute("password", password);
		return "recover-password";
	}

	@GetMapping("/report")
	public String report(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		model.addAttribute("reportStats", userService.findStatsByEmail(user.getEmail()));
		return "report";
	}
	
	@GetMapping("/games")
	public String games(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		return "games";
	}

	@GetMapping("/profile")
	public String profile(Model model) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		final User user = userService.findByEmail(authentication.getName());
		model.addAttribute("user", user);
		final UpdateUserDto updateUser = UpdateUserDto.builder()
				.email(user.getEmail())
				.btcWallet(user.getBtcWallet())
				.ethWallet(user.getEthWallet())
				.paypalEmail(user.getPaypalEmail())
				.build();
		model.addAttribute("updateUser", updateUser);
		addProfileDetails(model, user);
		return "profile";
	}

	private void addProfileDetails(Model model, User user) {
		model.addAttribute("user", user);
		String code = userService.getOrCreateReferralCode(user.getId());
		String referralUrl = UriComponentsBuilder.fromUriString(publicBaseUrl.replaceAll("/+$", ""))
				.path("/register").queryParam("ref", "{code}").encode().buildAndExpand(code).toUriString();
		String message = "Join me on Spiriponzi: " + referralUrl;
		model.addAttribute("referralCode", code);
		model.addAttribute("referralUrl", referralUrl);
		model.addAttribute("whatsappUrl", UriComponentsBuilder.fromUriString("https://wa.me/")
				.queryParam("text", "{message}").encode().buildAndExpand(message).toUriString());
		model.addAttribute("telegramUrl", UriComponentsBuilder.fromUriString("https://t.me/share/url")
				.queryParam("url", "{url}").queryParam("text", "{text}").encode()
				.buildAndExpand(referralUrl, "Join me on Spiriponzi!").toUriString());
		model.addAttribute("emailShareUrl", "mailto:?subject="
				+ UriUtils.encodeQueryParam("Join me on Spiriponzi", StandardCharsets.UTF_8)
				+ "&body=" + UriUtils.encodeQueryParam(message, StandardCharsets.UTF_8));
	}
}