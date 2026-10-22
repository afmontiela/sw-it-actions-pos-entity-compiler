import { Link } from "react-router-dom";
import { motion } from "framer-motion";
import { Button } from "@/components/ui/Button";
import { Card, CardBody } from "@/components/ui/Card";
import { slideUp } from "@/theme/motion";

interface NotFoundProps {
  title?: string;
  message?: string;
  backLabel?: string;
  backHref?: string;
}

export function NotFound({
  title = "Página no encontrada",
  message = "La ruta a la que intentas acceder no existe en la UI del monitor.",
  backLabel = "Volver al dashboard",
  backHref = "/",
}: NotFoundProps) {
  return (
    <motion.div
      variants={slideUp}
      initial="hidden"
      animate="visible"
      className="mx-auto max-w-xl py-16"
    >
      <Card>
        <CardBody className="flex flex-col items-center gap-4 py-12 text-center">
          <div
            aria-hidden
            className="flex h-20 w-20 items-center justify-center rounded-3xl bg-gradient-primary text-foreground-onPrimary text-3xl font-black shadow-lift"
          >
            404
          </div>
          <h1 className="text-xl font-semibold text-foreground">{title}</h1>
          <p className="text-sm text-foreground-muted">{message}</p>
          <Link to={backHref}>
            <Button variant="primary">{backLabel}</Button>
          </Link>
        </CardBody>
      </Card>
    </motion.div>
  );
}
