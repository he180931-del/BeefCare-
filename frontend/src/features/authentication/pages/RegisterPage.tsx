import { useRef, useState, type FormEvent } from "react";

import type { AuthClient, RegistrationRequest } from "../types";
import {
  normalizeEmail,
  validateRegistration,
} from "../validation/authValidation";
import {
  Alert,
  AuthShell,
  Form,
  FormField,
  primaryButtonClass,
} from "../components/AuthShell";
import {
  Divider,
  GoogleButton,
  PasswordField,
} from "../components/AuthControls";
import { ActionLink } from "../../../shared/ui";
import { AUTH_PATH } from "../domain/authPaths";
import { friendlyAccountError } from "../domain/authErrors";
import { useNavigate } from "react-router-dom";
import { LegalDialog } from "../components/LegalDialog";
import type { LegalKind } from "../domain/legalContent";

export function RegisterPage({ client }: { client: AuthClient }) {
  const navigate = useNavigate();
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [errors, setErrors] = useState<ReturnType<typeof validateRegistration>>(
    {},
  );
  const [error, setError] = useState<string | null>(null);
  const [duplicate, setDuplicate] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [legalKind, setLegalKind] = useState<LegalKind | null>(null);
  const registerTrigger = useRef<HTMLButtonElement>(null);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setError(null);
    setDuplicate(false);
    const request: RegistrationRequest = {
      fullName: fullName.trim(),
      email: normalizeEmail(email),
      password,
      confirmPassword,
      termsAccepted: true,
    };
    const nextErrors = validateRegistration({ ...request });
    setErrors(nextErrors);
    if (Object.keys(nextErrors).length) return;
    if (!client.register) {
      setError("Dịch vụ đăng ký chưa được nối với máy chủ.");
      return;
    }
    setLegalKind('terms');
  };

  const confirmRegistration = async () => {
    if (!client.register || submitting) return;
    const request: RegistrationRequest = {
      fullName: fullName.trim(),
      email: normalizeEmail(email),
      password,
      confirmPassword,
      termsAccepted: true,
    };
    setSubmitting(true);
    try {
      await client.register(request);
      navigate(AUTH_PATH.verification, {
        replace: true,
        state: {
          email: request.email,
          nextAllowedAt: new Date(Date.now() + 60_000).toISOString(),
        },
      });
    } catch (reason) {
      setError(friendlyAccountError(reason));
      const isDuplicate =
        typeof reason === "object" &&
        reason !== null &&
        "code" in reason &&
        (reason as { code?: unknown }).code === "MSG-FE01-10";
      setDuplicate(isDuplicate);
      // MSG-FE01-10 kèm link Đăng nhập / Quên mật khẩu chỉ hiện ở form: đóng hộp thoại Điều khoản để người dùng thấy link.
      if (isDuplicate) setLegalKind(null);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AuthShell
      title="Tạo tài khoản chủ trại"
      description="Tạo tài khoản để bắt đầu đăng ký trang trại."
      eyebrow="Đăng ký chủ trại"
      alert={
        error && !legalKind ? (
          <Alert>
            {error}
            {duplicate && (
              <span className="mt-2 flex gap-4">
                <ActionLink
                  to={AUTH_PATH.signIn}
                  state={{ email: normalizeEmail(email) }}
                >
                  Đăng nhập
                </ActionLink>
                <ActionLink
                  to={AUTH_PATH.forgot}
                  state={{ email: normalizeEmail(email) }}
                >
                  Quên mật khẩu
                </ActionLink>
              </span>
            )}
          </Alert>
        ) : null
      }
      footer={
        <>
          Đã có tài khoản?{" "}
          <ActionLink
            to={AUTH_PATH.signIn}
            state={email.trim() ? { email: normalizeEmail(email) } : undefined}
          >
            Đăng nhập
          </ActionLink>
        </>
      }
    >
      <div className="space-y-4">
        <GoogleButton client={client} label="Đăng ký bằng Google" />
        <Divider>hoặc dùng email</Divider>
        <Form onSubmit={submit}>
          <FormField
            id="register-name"
            label="Họ và tên"
            value={fullName}
            onChange={(event) => setFullName(event.target.value)}
            error={errors.fullName}
            placeholder="Tên chủ trại"
            autoComplete="name"
            maxLength={100}
            required
          />
          <FormField
            id="register-email"
            label="Email"
            type="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            error={errors.email}
            placeholder="email@example.com"
            autoComplete="email"
            maxLength={254}
            required
          />
          <PasswordField
            id="register-password"
            label="Mật khẩu"
            value={password}
            onChange={setPassword}
            error={errors.password}
            placeholder="Tối thiểu 8 ký tự"
            autoComplete="new-password"
          />
          <PasswordField
            id="register-confirm-password"
            label="Xác nhận mật khẩu"
            value={confirmPassword}
            onChange={setConfirmPassword}
            error={errors.confirmPassword}
            placeholder="Nhập lại mật khẩu"
            autoComplete="new-password"
          />
          <button
            ref={registerTrigger}
            type="submit"
            disabled={submitting}
            className={primaryButtonClass}
          >
            {submitting ? "Đang tạo tài khoản…" : "Tạo tài khoản"}
          </button>
        </Form>
      </div>
      {legalKind ? <LegalDialog
        initialKind={legalKind}
        onClose={() => setLegalKind(null)}
        onConfirm={confirmRegistration}
        confirming={submitting}
        error={error ?? undefined}
        returnFocusRef={registerTrigger}
      /> : null}
    </AuthShell>
  );
}
