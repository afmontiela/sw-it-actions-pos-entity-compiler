import type { Variants, Transition } from "framer-motion";

/**
 * Variants reutilizables de Framer Motion.
 * Siempre respetan `prefers-reduced-motion` cuando el provider raíz
 * tiene `<MotionConfig reducedMotion="user">`.
 */

const easeOut: Transition = { duration: 0.28, ease: [0.2, 0.8, 0.2, 1] };

export const fadeIn: Variants = {
  hidden: { opacity: 0 },
  visible: { opacity: 1, transition: easeOut },
  exit: { opacity: 0, transition: { duration: 0.15 } },
};

export const slideUp: Variants = {
  hidden: { opacity: 0, y: 12 },
  visible: { opacity: 1, y: 0, transition: easeOut },
  exit: { opacity: 0, y: -8, transition: { duration: 0.15 } },
};

export const slideInRight: Variants = {
  hidden: { opacity: 0, x: 24 },
  visible: { opacity: 1, x: 0, transition: easeOut },
  exit: { opacity: 0, x: -16, transition: { duration: 0.15 } },
};

export const pulseGlow: Variants = {
  idle: {
    boxShadow: "0 0 0 0 rgba(225, 0, 152, 0)",
  },
  active: {
    boxShadow: [
      "0 0 0 0 rgba(225, 0, 152, 0)",
      "0 0 16px 2px rgba(225, 0, 152, 0.55)",
      "0 0 0 0 rgba(225, 0, 152, 0)",
    ],
    transition: {
      duration: 2.0,
      repeat: Infinity,
      ease: "easeInOut",
    },
  },
};

export const stagger = {
  container: {
    hidden: { opacity: 0 },
    visible: {
      opacity: 1,
      transition: { staggerChildren: 0.04 },
    },
  },
  item: slideUp,
};
